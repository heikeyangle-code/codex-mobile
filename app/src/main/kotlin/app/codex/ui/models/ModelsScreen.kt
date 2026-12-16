package app.codex.ui.models

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codex.core.i18n.tr
import app.codex.ui.chat.CodexDesktopDialog
import app.codex.models.ChannelBApiProtocol
import app.codex.models.ChannelBProviderForm
import app.codex.models.ChannelBRepository
import app.codex.protocol.Account
import app.codex.protocol.AccountSecuritySetupNotice
import app.codex.protocol.AccountSession
import app.codex.protocol.AccountTokenUsageResponse
import app.codex.protocol.ModelInfo
import app.codex.protocol.ModelProviderCapabilities
import app.codex.protocol.ModelProviderSummary
import app.codex.protocol.RateLimitResetCreditsSummary
import app.codex.protocol.RateLimitSnapshot
import app.codex.protocol.ReasoningEffort
import app.codex.protocol.WorkspaceMessage
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.chat.CodexChatController
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Flame
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap

private data class ProviderFormRequest(
    val form: ChannelBProviderForm,
    val isNew: Boolean,
    val originalId: String?,
)

/**
 * Flagship Dual-Channel Models & Official Account Hub styled 100% in `CodexTheme`.
 * Accessed cleanly from Settings -> Account & Models so Deck 1 stays distraction-free.
 */
@Composable
fun CodexModelsScreen(
    controller: CodexModelsController = CodexModelsController.shared,
) {
    val context = LocalContext.current
    val p = LocalCodexPalette.current
    val ui by controller.state.collectAsStateWithLifecycle()
    val session by CodexAppServerHost.shared.session.collectAsStateWithLifecycle()
    val chatUi by CodexChatController.shared.ui.collectAsStateWithLifecycle()
    val gwState by ChannelBRepository.gatewayState.collectAsStateWithLifecycle()

    var providerQuery by remember { mutableStateOf("") }
    var providerFilter by remember { mutableStateOf(ProviderFilter.All) }
    var showAllProviders by remember { mutableStateOf(false) }

    var showUnifiedPicker by remember { mutableStateOf(false) }
    var showScopedSheet by remember { mutableStateOf(false) }
    var showThinkingSheet by remember { mutableStateOf(false) }
    var openProviderId by remember { mutableStateOf<String?>(null) }
    var formRequest by remember { mutableStateOf<ProviderFormRequest?>(null) }
    var showJsonSheet by remember { mutableStateOf(false) }
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var showCloudAuthSheet by remember { mutableStateOf(false) }

    LaunchedEffect(session.accountRefreshEpoch) {
        controller.refresh(context)
    }

    // Lazily boot the Pi-AI gateway ONLY when the user navigates to Channel B (keeps Channel A zero Node.js at boot!)
    LaunchedEffect(ui.selectedTab) {
        if (ui.selectedTab == CodexModelsController.ChannelTab.ExtendedB && ui.piCatalog == null && !ui.piCatalogLoading) {
            controller.loadPiCatalog(context, forceStartGateway = true)
        }
    }

    val allProviderFacts = remember(ui.channelBProviders, ui.piCatalog, ui.activeProviderId) {
        buildProviderFactsList(
            configuredForms = ui.channelBProviders,
            activeCodexProviderId = ui.activeProviderId,
            codexIdFor = ChannelBRepository::codexProviderIdFor,
            piProviders = ui.piCatalog?.providers.orEmpty(),
        )
    }
    val providerNameMap = remember(allProviderFacts) {
        allProviderFacts.associate { it.id.lowercase() to it.title }
    }
    val providerFormMap = remember(ui.channelBProviders) {
        ui.channelBProviders.associateBy { it.id.lowercase() }
    }
    val unifiedProviders = remember(allProviderFacts, providerQuery, providerFilter, showAllProviders) {
        buildUnifiedProviders(
            all = allProviderFacts,
            query = providerQuery,
            filter = providerFilter,
            expanded = showAllProviders,
        )
    }
    val nativeProviderId = ui.activeNativeProviderId.ifBlank { "openai" }
    val nativeProviderDisplayName = remember(ui.nativeProviders, nativeProviderId) {
        ui.nativeProviders.firstOrNull { it.id.equals(nativeProviderId, ignoreCase = true) }?.name
            ?.takeIf { it.isNotBlank() }
            ?: if (nativeProviderId.equals("openai", ignoreCase = true)) "OpenAI" else nativeProviderId
    }
    val allSelectableModels = remember(ui.nativeModels, nativeProviderId, nativeProviderDisplayName, ui.channelBProviders, ui.piCatalog, providerNameMap, providerFormMap) {
        val seen = HashSet<String>()
        buildList {
            ui.nativeModels.forEach { m ->
                val key = "$nativeProviderId/${m.model}".lowercase()
                if (seen.add(key)) {
                    add(
                        ModelFacts(
                            providerId = nativeProviderId,
                            providerName = tr("$nativeProviderDisplayName · Codex 原生", "$nativeProviderDisplayName · Codex Native"),
                            id = m.model,
                            name = m.displayName.ifBlank { m.model },
                            reasoning = m.supportedReasoningEfforts.isNotEmpty(),
                            images = m.inputModalities.any { it.equals("image", ignoreCase = true) },
                            contextWindow = null,
                            isNativeChannelA = true,
                            supportedThinkingLevels = m.supportedReasoningEfforts.map { it.reasoningEffort.name.lowercase() },
                        ),
                    )
                }
            }
            ui.piCatalog?.models?.filter { it.available }?.forEach { pm ->
                val key = "${pm.provider}/${pm.id}".lowercase()
                if (seen.add(key)) {
                    add(
                        pm.toModelFacts(
                            providerDisplayName = providerNameMap[pm.provider.lowercase()] ?: pm.provider,
                            form = providerFormMap[pm.provider.lowercase()],
                        ),
                    )
                }
            }
            ui.channelBProviders.forEach { prov ->
                prov.models.forEach { m ->
                    val key = "${prov.id}/${m.id}".lowercase()
                    if (seen.add(key)) add(m.toModelFacts(prov))
                }
            }
        }
    }
    val activeModelFact = remember(allSelectableModels, ui.activeModelId, ui.activeProviderId) {
        allSelectableModels.firstOrNull { m ->
            m.id == ui.activeModelId &&
                (if (m.isNativeChannelA) ui.activeProviderId == "openai" || ui.activeProviderId.isBlank()
                else ChannelBRepository.codexProviderIdFor(m.providerId).equals(ui.activeProviderId, ignoreCase = true))
        } ?: allSelectableModels.firstOrNull { it.id == ui.activeModelId }
    }
    val activeSupportedEfforts = remember(ui.nativeModels, activeModelFact, ui.activeModelId) {
        val native = ui.nativeModels.firstOrNull { it.model == ui.activeModelId }
        val nativeList = native?.supportedReasoningEfforts?.map { it.reasoningEffort }.orEmpty()
        if (nativeList.isNotEmpty()) {
            nativeList
        } else {
            val piLevels = activeModelFact?.supportedThinkingLevels.orEmpty().mapNotNull { lvl ->
                when (lvl.lowercase()) {
                    "off", "none" -> ReasoningEffort.None
                    "minimal" -> ReasoningEffort.Minimal
                    "low" -> ReasoningEffort.Low
                    "medium" -> ReasoningEffort.Medium
                    "high" -> ReasoningEffort.High
                    "xhigh" -> ReasoningEffort.XHigh
                    "max" -> ReasoningEffort.Max
                    else -> null
                }
            }.distinct()
            piLevels.ifEmpty {
                listOf(
                    ReasoningEffort.None,
                    ReasoningEffort.Low,
                    ReasoningEffort.Medium,
                    ReasoningEffort.High,
                    ReasoningEffort.XHigh,
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
    ) {
        // Clean segmented Native / Pi-AI Providers bar + refresh button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ModelsPageHorizontal, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CodexSegmentedTrack(
                options = listOf(
                    tr("Codex 原生", "Codex Native"),
                    tr("Pi-AI 供应商", "Pi-AI Providers"),
                ),
                selectedIndex = if (ui.selectedTab == CodexModelsController.ChannelTab.NativeA) 0 else 1,
                onSelect = { idx ->
                    controller.selectTab(
                        if (idx == 0) CodexModelsController.ChannelTab.NativeA
                        else CodexModelsController.ChannelTab.ExtendedB,
                    )
                },
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.surfaceWell)
                    .border(0.5.dp, p.border, RoundedCornerShape(10.dp))
                    .clickable {
                        controller.refresh(context)
                        if (ui.selectedTab == CodexModelsController.ChannelTab.ExtendedB) {
                            controller.loadPiCatalog(context, forceStartGateway = true)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.RefreshCw, tr("刷新", "Refresh"), tint = p.inkSecondary, modifier = Modifier.size(16.dp))
            }
        }

        if (ui.loading || ui.piCatalogLoading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = p.accent,
                trackColor = p.surfaceWell,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Banners
            ui.errorMessage?.let { err ->
                item(key = "err") {
                    FormBanner(
                        text = err,
                        tone = p.danger,
                        icon = Lucide.X,
                        onDismiss = { controller.clearBanner() },
                        modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                    )
                }
            }
            ui.piCatalogError?.let { err ->
                item(key = "pi_err") {
                    FormBanner(
                        text = err,
                        tone = p.warning,
                        icon = Lucide.ShieldAlert,
                        title = tr("Pi-AI 网关目录提示", "Pi-AI Catalog Notice"),
                        onDismiss = { controller.clearBanner() },
                        modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                    )
                }
            }
            ui.statusBanner?.let { msg ->
                item(key = "status") {
                    FormBanner(
                        text = msg,
                        tone = p.success,
                        icon = Lucide.Check,
                        onDismiss = { controller.clearBanner() },
                        modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                    )
                }
            }

            // Active Session Model Hero Card (shared across both channels!)
            item(key = "active_hero") {
                ActiveModelHeroCard(
                    activeModelId = ui.activeModelId,
                    activeProviderId = ui.activeProviderId,
                    activeFact = activeModelFact,
                    totalModelsCount = allSelectableModels.size,
                    gwState = gwState,
                    currentEffort = chatUi.effort,
                    supportedEfforts = activeSupportedEfforts,
                    capabilities = ui.providerCapabilities,
                    onSelectEffort = { CodexChatController.shared.setEffort(it) },
                    onOpenPicker = { showUnifiedPicker = true },
                )
            }

            if (ui.selectedTab == CodexModelsController.ChannelTab.NativeA) {
                // ---- CHANNEL A: CODEX NATIVE ----
                ui.securitySetupNotice?.let { notice ->
                    item(key = "ch_a_security_notice") {
                        SecuritySetupNoticeBanner(
                            notice = notice,
                            onAction = { url ->
                                if (url.isNotBlank()) controller.openUrlInCustomTab(context, url)
                            },
                        )
                    }
                }
                if (ui.workspaceMessages.isNotEmpty()) {
                    item(key = "ch_a_workspace_msgs") {
                        WorkspaceMessagesBanner(ui.workspaceMessages)
                    }
                }

                item(key = "ch_a_account_hdr") {
                    ModelsSectionLabel(
                        text = tr("官方账号与认证（零 Node 依赖）", "Official Account & Auth (Zero Node.js)"),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                item(key = "ch_a_account_card") {
                    ChannelAAccountCard(
                        account = ui.account,
                        deviceCode = ui.deviceCode,
                        onChatGptLogin = { controller.startChatGptOAuth(context) },
                        onDeviceCodeLogin = { controller.startDeviceCodeLogin() },
                        onCancelDeviceCode = { controller.cancelDeviceCodeLogin() },
                        onOpenUrl = { controller.openUrlInCustomTab(context, it) },
                        onApiKeyClick = { showApiKeyDialog = true },
                        onLogout = { controller.logout(context) },
                    )
                }

                item(key = "ch_a_cloud_auth_card") {
                    ModelsCard {
                        ActionRow(
                            title = tr("企业云认证、Gateway OAuth 与身份核验", "Cloud Auth, Gateway OAuth & Verification"),
                            detail = tr(
                                "管理 Gateway OAuth、AWS Bedrock、GCP Vertex、供应商配置与生物/身份核验",
                                "Manage Gateway OAuth, AWS Bedrock, GCP Vertex, provider config & verification",
                            ),
                            icon = Lucide.ShieldCheck,
                            onClick = { showCloudAuthSheet = true },
                        )
                    }
                }

                if (ui.account != null || ui.accountSessions.isNotEmpty()) {
                    item(key = "ch_a_sessions_hdr") {
                        ModelsSectionLabel(tr("工作区与账号会话", "Workspaces & Account Sessions"))
                    }
                    item(key = "ch_a_sessions_card") {
                        AccountSessionsCard(
                            sessions = ui.accountSessions,
                            activeSessionId = ui.activeSessionId,
                            onSwitch = { sessionId, accountId ->
                                controller.switchAccountSession(context, sessionId, accountId)
                            },
                            onAddSession = {
                                controller.addAccountSession(context, switchToAdded = true)
                            },
                        )
                    }
                }

                ui.rateLimits?.let { limits ->
                    item(key = "ch_a_limits_hdr") {
                        ModelsSectionLabel(tr("官方配额与余额", "Official Rate Limits & Credits"))
                    }
                    item(key = "ch_a_limits_card") {
                        RateLimitsCard(
                            limits = limits,
                            resetCredits = ui.resetCredits,
                            onConsumeResetCredit = { creditId ->
                                controller.consumeResetCredit(context, creditId)
                            },
                            onSendCreditsNudge = {
                                controller.sendAddCreditsNudgeEmail(context)
                            },
                        )
                    }
                }

                ui.tokenUsageStats?.takeIf { stats ->
                    (stats.summary.lifetimeTokens ?: 0L) > 0L ||
                        (stats.summary.currentStreakDays ?: 0L) > 0L ||
                        !stats.dailyUsageBuckets.isNullOrEmpty()
                }?.let { usage ->
                    item(key = "ch_a_usage_hdr") {
                        ModelsSectionLabel(tr("Codex 用量统计", "Codex Token Usage"))
                    }
                    item(key = "ch_a_usage_card") {
                        TokenUsageStatsCard(usage)
                    }
                }

                if (ui.nativeProviders.size > 1 && ui.canChangeDefaultProvider) {
                    item(key = "ch_a_providers_hdr") {
                        ModelsSectionLabel(tr("原生模型供应商", "Native Model Providers"))
                    }
                    item(key = "ch_a_providers_card") {
                        NativeProvidersStrip(
                            providers = ui.nativeProviders,
                            activeProviderId = ui.activeProviderId,
                            onSelect = { providerId -> controller.setDefaultNativeProvider(context, providerId) },
                        )
                    }
                }

                item(key = "ch_a_models_hdr") {
                    ModelsSectionLabel(
                        text = tr("Codex 原生模型目录（${ui.nativeModels.size}）", "Codex Native Models (${ui.nativeModels.size})"),
                    )
                }
                item(key = "ch_a_models_card") {
                    ModelsCard {
                        if (ui.nativeModels.isEmpty()) {
                            Text(
                                text = tr(
                                    "登录 ChatGPT 或配置 OpenAI API Key 后，官方模型目录会自动载入。",
                                    "Sign in with ChatGPT or add an OpenAI API key to load the official model catalog.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                                modifier = Modifier.padding(ModelsCardPadding),
                            )
                        } else {
                            Column {
                                ui.nativeModels.forEachIndexed { idx, m ->
                                    if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                    val isCurrent = ui.activeModelId == m.model &&
                                        (ui.activeProviderId.equals(nativeProviderId, ignoreCase = true) || ui.activeProviderId.isBlank())
                                    val fact = ModelFacts(
                                        providerId = nativeProviderId,
                                        providerName = nativeProviderDisplayName,
                                        id = m.model,
                                        name = m.displayName.ifBlank { m.model },
                                        reasoning = m.supportedReasoningEfforts.isNotEmpty(),
                                        images = m.inputModalities.any { it.equals("image", ignoreCase = true) },
                                        contextWindow = null,
                                        isNativeChannelA = true,
                                    )
                                    ModelRow(
                                        model = fact,
                                        current = isCurrent,
                                        selected = isCurrent,
                                        onClick = { controller.selectNativeModel(context, m.model, nativeProviderId) },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // ---- CHANNEL B: FULL @earendil-works/pi-ai@1.10.0 UNIFIED PROVIDERS ----
                item(key = "ch_b_header") {
                    Column(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val totalPiModels = ui.piCatalog?.models?.size ?: 0
                        ModelsSectionLabel(
                            text = if (unifiedProviders.counts.connected > 0) {
                                tr(
                                    "Pi-AI 供应商（已连接 ${unifiedProviders.counts.connected} / ${unifiedProviders.counts.all}）",
                                    "Pi-AI Providers (${unifiedProviders.counts.connected}/${unifiedProviders.counts.all} connected)",
                                )
                            } else {
                                tr("Pi-AI 供应商（${unifiedProviders.counts.all}）", "Pi-AI Providers (${unifiedProviders.counts.all})")
                            },
                            subtitle = if (totalPiModels > 0) {
                                tr(
                                    "Pi-AI v${ui.piCatalog?.piAiVersion ?: "1.10.0"} · 共内置 $totalPiModels 个模型，全部完整兼容 Codex 工具链",
                                    "Pi-AI v${ui.piCatalog?.piAiVersion ?: "1.10.0"} · $totalPiModels models with full Codex tool support",
                                )
                            } else {
                                tr(
                                    "正在按需启动本地 Pi-AI 网关加载全部 44 家官方供应商…",
                                    "Starting loopback Pi-AI gateway to load all 44 built-in providers…",
                                )
                            },
                            trailing = {
                                FormActionChip(
                                    label = tr("自定义", "Custom"),
                                    icon = Lucide.Plus,
                                    accent = true,
                                    onClick = {
                                        formRequest = ProviderFormRequest(
                                            form = ChannelBProviderForm(api = ChannelBApiProtocol.OpenAICompletions.wireId, authHeader = true),
                                            isNew = true,
                                            originalId = null,
                                        )
                                    },
                                )
                            },
                        )
                        CodexSearchField(
                            value = providerQuery,
                            onValueChange = { providerQuery = it },
                            placeholder = tr("搜索 44 家供应商（Anthropic、Copilot、OpenRouter、Gemini…）", "Search 44 providers (Anthropic, Copilot, OpenRouter, Gemini…)"),
                            modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = ModelsPageHorizontal),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ProviderFilter.entries.forEach { f ->
                                val count = unifiedProviders.counts.countOf(f)
                                if (f == ProviderFilter.All || count > 0 || providerFilter == f) {
                                    CodexChip(
                                        text = "${f.label} · $count",
                                        selected = providerFilter == f,
                                        onClick = { providerFilter = f },
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "ch_b_unified_card") {
                    val canCollapse = providerFilter == ProviderFilter.All && providerQuery.isBlank() &&
                        (unifiedProviders.hiddenCount > 0 || showAllProviders)
                    ModelsCard {
                        Column {
                            if (unifiedProviders.visible.isEmpty()) {
                                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = tr("没有匹配的供应商", "No matching providers"),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                    )
                                    Text(
                                        text = tr("换个关键词，或在下方添加任意 OpenAI / Anthropic / Gemini 兼容端点。", "Try another keyword, or add any OpenAI/Anthropic/Gemini endpoint below."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                    )
                                }
                            } else {
                                unifiedProviders.visible.forEachIndexed { idx, prov ->
                                    if (idx > 0) ModelsDivider(startIndent = 64.dp)
                                    ProviderRow(
                                        facts = prov,
                                        onClick = { openProviderId = prov.id },
                                    )
                                }
                            }

                            if (canCollapse) {
                                ModelsDivider()
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showAllProviders = !showAllProviders }
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (showAllProviders) {
                                            tr("收起更多供应商", "Show fewer providers")
                                        } else {
                                            tr("展开其余 ${unifiedProviders.hiddenCount} 家供应商", "Show ${unifiedProviders.hiddenCount} more providers")
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = p.accent,
                                    )
                                }
                            }

                            ModelsDivider()
                            ActionRow(
                                title = tr("添加自定义供应商 / 代理端点", "Add Custom Provider / Proxy"),
                                detail = tr("接入任意 OpenAI / Anthropic / Gemini / Bedrock / Responses 兼容接口，支持完整 compat 与 /models 探测", "Connect any OpenAI/Anthropic/Gemini/Bedrock/Responses endpoint with full compat & /models probe"),
                                icon = Lucide.Plus,
                                onClick = {
                                    formRequest = ProviderFormRequest(
                                        form = ChannelBProviderForm(api = ChannelBApiProtocol.OpenAICompletions.wireId, authHeader = true),
                                        isNew = true,
                                        originalId = null,
                                    )
                                },
                            )
                            ModelsDivider(startIndent = 64.dp)
                            ActionRow(
                                title = tr("导入 / 编辑 models.json", "Import / Edit models.json"),
                                detail = tr("选择 .json 文件或粘贴标准 models.json（支持 JSONC 注释），自动补齐模型能力", "Pick a .json file or paste models.json (JSONC supported) with auto capability enrichment"),
                                icon = Lucide.FileCode2,
                                onClick = { showJsonSheet = true },
                            )
                        }
                    }
                }

                // Advanced Model Behavior Card (1:1 from pi-android: Scoped Models, Per-Model Thinking Levels, Cache Retention)
                item(key = "ch_b_behavior_hdr") {
                    ModelsSectionLabel(
                        text = tr("模型行为与缓存策略", "Model Behavior & Prompt Cache"),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                item(key = "ch_b_behavior_card") {
                    ModelsCard {
                        Column {
                            val scopedCount = ui.piPrefs.scopedModels.size
                            ActionRow(
                                title = tr("作用域与常用循环模型", "Scoped & Cycling Models"),
                                detail = if (scopedCount == 0) {
                                    tr("当前循环全部可用模型；点击挑选常用模型置顶", "Cycling all available models; tap to pin favorites")
                                } else {
                                    tr("已选 $scopedCount 个常用模型（将在对话控制台置顶）", "$scopedCount models pinned in chat model console")
                                },
                                icon = Lucide.Sparkles,
                                onClick = { showScopedSheet = true },
                            )
                            ModelsDivider(startIndent = 64.dp)
                            val overrideCount = ui.piPrefs.modelThinkingLevels.size
                            ActionRow(
                                title = tr("逐模型默认思考等级", "Per-Model Thinking Levels"),
                                detail = if (overrideCount == 0) {
                                    tr("所有模型跟随全局思考等级；点击为单个模型单独设定", "All models follow global effort; tap to override per model")
                                } else {
                                    tr("已为 $overrideCount 个推理模型配置专属思考等级", "$overrideCount reasoning model(s) configured with custom effort")
                                },
                                icon = Lucide.Zap,
                                onClick = { showThinkingSheet = true },
                            )
                            ModelsDivider(startIndent = ModelsCardPadding)
                            Column(
                                modifier = Modifier.padding(ModelsCardPadding),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = tr("提示词缓存保留时长（Prompt Cache Retention）", "Prompt Cache Retention"),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = p.ink,
                                )
                                Text(
                                    text = tr(
                                        "用于 Anthropic / OpenAI / Gemini 提示词缓存，降低长上下文重复计费与首字延迟",
                                        "Controls prompt caching on Anthropic / OpenAI / Gemini to cut cost & TTFT",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.inkMuted,
                                )
                                val retIdx = when (ui.piPrefs.cacheRetention.lowercase()) {
                                    "none", "off" -> 0
                                    "long" -> 2
                                    else -> 1
                                }
                                CodexSegmentedTrack(
                                    options = listOf(
                                        tr("关闭", "Off"),
                                        tr("短时 5m", "Short 5m"),
                                        tr("长时 1h", "Long 1h"),
                                    ),
                                    selectedIndex = retIdx,
                                    onSelect = { idx ->
                                        val next = when (idx) {
                                            0 -> "none"
                                            2 -> "long"
                                            else -> "short"
                                        }
                                        controller.setCacheRetention(context, next)
                                    },
                                )
                            }
                        }
                    }
                }

                // Loopback SSE Gateway Live Status Footer
                item(key = "ch_b_gateway_status") {
                    ModelsCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (gwState.running) p.success else p.inkMuted.copy(alpha = 0.5f)),
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (gwState.running) {
                                        tr(
                                            "Pi-AI /v1/responses 网关运行中 · 127.0.0.1:${gwState.port}",
                                            "Pi-AI /v1/responses gateway active · 127.0.0.1:${gwState.port}",
                                        )
                                    } else {
                                        tr("Pi-AI /v1/responses 网关按需待命（零常驻占用）", "Pi-AI /v1/responses gateway on standby (zero idle RAM)")
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                    color = p.ink,
                                )
                                gwState.error?.let { gwErr ->
                                    Text(gwErr, style = MaterialTheme.typography.bodySmall, color = p.danger)
                                }
                            }
                            if (!gwState.running && !ui.piCatalogLoading) {
                                FormActionChip(
                                    label = tr("启动", "Start"),
                                    accent = true,
                                    onClick = { controller.loadPiCatalog(context, forceStartGateway = true) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Unified cross-channel model picker (Channel A + ALL available connected Channel B Pi-AI models!)
    if (showUnifiedPicker) {
        CodexUnifiedModelPickerSheet(
            models = allSelectableModels,
            activeProviderId = ui.activeProviderId,
            activeModelId = ui.activeModelId,
            codexIdFor = ChannelBRepository::codexProviderIdFor,
            onDismiss = { showUnifiedPicker = false },
            onPick = { picked ->
                if (picked.isNativeChannelA) {
                    controller.selectNativeModel(context, picked.id, picked.providerId.ifBlank { nativeProviderId })
                } else {
                    controller.activatePiModel(context, picked.providerId, picked.providerName, picked.id)
                }
            },
        )
    }

    // Scoped & Cycling Models Sheet
    if (showScopedSheet) {
        CodexScopedModelsSheet(
            models = allSelectableModels,
            initialScoped = ui.piPrefs.scopedModels,
            onDismiss = { showScopedSheet = false },
            onSave = { keys -> controller.updateScopedModels(context, keys) },
        )
    }

    // Per-Model Thinking Levels Sheet
    if (showThinkingSheet) {
        CodexModelThinkingLevelsSheet(
            models = allSelectableModels,
            overrides = ui.piPrefs.modelThinkingLevels,
            defaultLevel = chatUi.effort.name.lowercase(),
            onDismiss = { showThinkingSheet = false },
            onSetLevel = { key, level -> controller.setModelThinkingLevel(context, key, level) },
        )
    }

    // Provider Connect & Detail Sheet (full Pi-AI OAuth + API key + custom endpoint + models catalog)
    openProviderId?.let { pid ->
        val facts = allProviderFacts.firstOrNull { it.id == pid }
        if (facts != null) {
            val providerPiModels = remember(ui.piCatalog, pid) {
                ui.piCatalog?.models?.filter { it.provider.equals(pid, ignoreCase = true) }.orEmpty()
            }
            CodexProviderDetailSheet(
                facts = facts,
                piModelsForProvider = providerPiModels,
                oauthSession = ui.piOAuthSession,
                activeCodexProviderId = ui.activeProviderId,
                activeModelId = ui.activeModelId,
                codexIdFor = ChannelBRepository::codexProviderIdFor,
                onDismiss = { openProviderId = null },
                onStartOAuth = { id -> controller.startPiOAuth(context, id) },
                onSubmitOAuthPrompt = { value -> controller.submitPiOAuthPrompt(value) },
                onCancelOAuth = { controller.cancelPiOAuth() },
                onOpenUrl = { url -> controller.openUrlInCustomTab(context, url) },
                onSavePiApiKey = { id, key, cb -> controller.savePiApiKey(context, id, key, cb) },
                onLogoutPiProvider = { id, cb -> controller.logoutPiProvider(context, id, cb) },
                onSaveForm = { form, origId ->
                    controller.saveChannelBProvider(context, form, origId)
                },
                onDeleteProvider = { id ->
                    controller.deleteChannelBProvider(context, id)
                },
                onActivatePiModel = { provId, provName, modelId ->
                    controller.activatePiModel(context, provId, provName, modelId)
                },
                onSaveAndActivateFormModel = { form, origId, modelId ->
                    controller.saveAndActivateChannelBModel(context, form, origId, modelId)
                },
                onEditFullForm = { form, isNew ->
                    openProviderId = null
                    formRequest = ProviderFormRequest(
                        form = form,
                        isNew = isNew,
                        originalId = if (isNew) null else form.id,
                    )
                },
            )
        }
    }

    // Full Lossless Provider Form Sheet
    formRequest?.let { req ->
        val customIds = remember(ui.channelBProviders) { ui.channelBProviders.map { it.id.trim().lowercase() }.toSet() }
        CodexProviderFormSheet(
            initial = req.form,
            isNew = req.isNew,
            existingCustomIds = customIds,
            onDismiss = { formRequest = null },
            onSave = { saved, origId ->
                controller.saveChannelBProvider(context, saved, origId) {
                    formRequest = null
                }
            },
            onDelete = if (!req.isNew) {
                { id ->
                    controller.deleteChannelBProvider(context, id)
                    formRequest = null
                }
            } else null,
        )
    }

    // JSON / JSONC Bulk Import Sheet
    if (showJsonSheet) {
        CodexModelsJsonSheet(
            onDismiss = { showJsonSheet = false },
            onImported = {
                controller.refresh(context)
                if (gwState.running) controller.loadPiCatalog(context, forceStartGateway = false)
            },
        )
    }

    // Channel A OpenAI API Key dialog
    if (showApiKeyDialog) {
        var apiKeyInput by remember { mutableStateOf("") }
        CodexDesktopDialog(
            title = tr("使用 OpenAI API Key 登录", "Sign in with OpenAI API Key"),
            subtitle = tr("密钥直接写入官方 auth.json，不经任何中转。", "Saved directly into official auth.json with zero proxy."),
            icon = Lucide.KeyRound,
            onDismiss = { showApiKeyDialog = false },
            confirmLabel = tr("登录", "Sign In"),
            confirmEnabled = apiKeyInput.isNotBlank(),
            onConfirm = {
                controller.loginWithApiKey(context, apiKeyInput)
                showApiKeyDialog = false
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                placeholder = "sk-...",
                secret = true,
            )
        }
    }

    if (showCloudAuthSheet) {
        CodexCloudAuthVerificationSheet(
            controller = controller,
            onDismiss = { showCloudAuthSheet = false },
        )
    }
}

@Composable
private fun ActiveModelHeroCard(
    activeModelId: String,
    activeProviderId: String,
    activeFact: ModelFacts?,
    totalModelsCount: Int,
    gwState: ChannelBRepository.GatewayState,
    currentEffort: ReasoningEffort,
    supportedEfforts: List<ReasoningEffort>,
    capabilities: ModelProviderCapabilities?,
    onSelectEffort: (ReasoningEffort) -> Unit,
    onOpenPicker: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val hasModel = activeModelId.isNotBlank()
    val isChannelB = activeProviderId.startsWith("cb_")

    ModelsCard(accent = hasModel) {
        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (hasModel) p.accentSoft else p.surfaceWell)
                        .border(0.5.dp, if (hasModel) p.accent.copy(alpha = 0.5f) else p.border, RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (hasModel) Lucide.Sparkles else Lucide.Cpu,
                        contentDescription = null,
                        tint = if (hasModel) p.accent else p.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (hasModel) tr("当前会话模型", "Active Session Model") else tr("尚未选择模型", "No Model Selected"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (hasModel) p.accent else p.inkMuted,
                    )
                    Text(
                        text = activeFact?.title ?: activeModelId.ifBlank { tr("选择或连接任意供应商以开始", "Connect a provider below to start") },
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (hasModel) {
                val heroTags = buildList<Pair<String, Boolean>> {
                    add((activeFact?.providerName ?: activeProviderId.ifBlank { "openai" }) to false)
                    if (isChannelB) {
                        add(
                            (if (gwState.running) tr("网关 :${gwState.port}", "GW :${gwState.port}") else tr("自定义网关", "Custom GW")) to true,
                        )
                    } else {
                        add(tr("官方直连", "Direct") to false)
                        if (capabilities?.webSearch == true) add(tr("联网搜索", "Web Search") to false)
                        if (capabilities?.imageGeneration == true) add(tr("图像生成", "Image Gen") to false)
                    }
                    activeFact?.let { addAll(capabilityTags(it)) }
                }
                TagRow(heroTags)
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = tr("推理思考深度", "Reasoning Effort"),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = p.inkMuted,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    supportedEfforts.forEach { eff ->
                        val label = when (eff) {
                            ReasoningEffort.None -> tr("极速", "Off")
                            ReasoningEffort.Minimal -> tr("极简", "Minimal")
                            ReasoningEffort.Low -> tr("轻度", "Low")
                            ReasoningEffort.Medium -> tr("均衡", "Med")
                            ReasoningEffort.High -> tr("深度", "High")
                            ReasoningEffort.XHigh -> tr("超深", "XHigh")
                            ReasoningEffort.Max -> tr("极限", "Max")
                            ReasoningEffort.Ultra -> tr("极致", "Ultra")
                            ReasoningEffort.Persistent -> tr("持久", "∞")
                        }
                        CodexChip(
                            text = label,
                            selected = currentEffort == eff,
                            onClick = { onSelectEffort(eff) },
                        )
                    }
                }
            }

            if (totalModelsCount > 0) {
                PrimaryAction(
                    text = if (hasModel) tr("更换模型（$totalModelsCount 可用）", "Switch Model ($totalModelsCount available)")
                    else tr("选择模型（$totalModelsCount 可用）", "Select Model ($totalModelsCount available)"),
                    fullWidth = true,
                    onClick = onOpenPicker,
                )
            }
        }
    }
}

@Composable
private fun SecuritySetupNoticeBanner(
    notice: AccountSecuritySetupNotice,
    onAction: (String) -> Unit,
) {
    val p = LocalCodexPalette.current
    ModelsCard {
        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.ShieldAlert, null, tint = p.warning, modifier = Modifier.size(16.dp))
                Text(
                    text = notice.title.ifBlank { tr("账号安全提示", "Account Security Notice") },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                )
            }
            if (notice.description.isNotBlank()) {
                Text(
                    text = notice.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkSecondary,
                )
            }
            if (notice.action.url.isNotBlank()) {
                FormActionChip(
                    label = notice.action.label.ifBlank { tr("前往完成设置", "Complete Setup") },
                    icon = Lucide.ExternalLink,
                    accent = true,
                    onClick = { onAction(notice.action.url) },
                )
            }
        }
    }
}

@Composable
private fun WorkspaceMessagesBanner(messages: List<WorkspaceMessage>) {
    val p = LocalCodexPalette.current
    Column(
        modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        messages.take(3).forEach { msg ->
            FormBanner(
                text = msg.messageBody,
                tone = p.accent,
                icon = Lucide.Sparkles,
                title = msg.messageType.takeIf { it.isNotBlank() },
            )
        }
    }
}

@Composable
private fun ChannelAAccountCard(
    account: Account?,
    deviceCode: CodexModelsController.DeviceCodePrompt?,
    onChatGptLogin: () -> Unit,
    onDeviceCodeLogin: () -> Unit,
    onCancelDeviceCode: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onApiKeyClick: () -> Unit,
    onLogout: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val context = LocalContext.current

    ModelsCard {
        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (account != null) p.successSoft else p.surfaceWell),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (account != null) Lucide.ShieldCheck else Lucide.KeyRound,
                        contentDescription = null,
                        tint = if (account != null) p.success else p.inkSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = when (account) {
                            is Account.Chatgpt -> account.email.orEmpty().ifBlank { "ChatGPT ${account.planType.orEmpty()}" }
                            is Account.ApiKey -> tr("OpenAI API Key 已连接", "OpenAI API Key Connected")
                            is Account.AmazonBedrock -> tr("Amazon Bedrock 已连接", "Amazon Bedrock Connected")
                            Account.Gcp -> tr("Google Cloud (GCP) 已连接", "Google Cloud (GCP) Connected")
                            null -> tr("未登录官方 Codex 账号", "Not signed in to Codex")
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when (account) {
                            is Account.Chatgpt -> {
                                val plan = account.planType.orEmpty().uppercase().ifBlank { "PRO" }
                                val ws = account.workspaceName?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                                tr("ChatGPT $plan 订阅$ws · 直连官方接口", "ChatGPT $plan$ws · Direct official API")
                            }
                            is Account.ApiKey -> tr("直连 OpenAI Responses API（零 Node）", "Direct OpenAI Responses API (Zero Node)")
                            is Account.AmazonBedrock -> tr("Amazon Bedrock 原生凭据", "Amazon Bedrock native credentials")
                            Account.Gcp -> tr("Google Cloud 原生凭据", "Google Cloud native credentials")
                            null -> tr("支持 ChatGPT OAuth、设备码或 API Key，无需 Node.js", "Supports ChatGPT OAuth, Device Code, or API Key — zero Node.js")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                    )
                }
                if (account != null) {
                    FormActionChip(
                        label = tr("退出", "Sign Out"),
                        icon = Lucide.LogOut,
                        onClick = onLogout,
                    )
                }
            }

            if (deviceCode != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.accentSoft)
                        .border(0.5.dp, p.accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = tr("请在浏览器输入设备验证码：", "Enter this device code in your browser:"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = deviceCode.userCode,
                                style = CodexTabularMonoStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                                color = p.accent,
                            )
                            FormActionChip(
                                label = tr("复制", "Copy"),
                                icon = Lucide.Copy,
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Codex Device Code", deviceCode.userCode))
                                },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryAction(
                                text = tr("打开验证页", "Open Verification Page"),
                                modifier = Modifier.weight(1f),
                                onClick = { onOpenUrl(deviceCode.verificationUrl) },
                            )
                            SecondaryAction(
                                text = tr("取消", "Cancel"),
                                onClick = onCancelDeviceCode,
                            )
                        }
                    }
                }
            }

            if (account == null) {
                PrimaryAction(
                    text = tr("使用 ChatGPT 账号登录（OAuth）", "Sign in with ChatGPT (OAuth)"),
                    fullWidth = true,
                    onClick = onChatGptLogin,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecondaryAction(
                        text = tr("设备码登录", "Device Code"),
                        modifier = Modifier.weight(1f),
                        onClick = onDeviceCodeLogin,
                    )
                    SecondaryAction(
                        text = "OpenAI API Key",
                        modifier = Modifier.weight(1f),
                        onClick = onApiKeyClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountSessionsCard(
    sessions: List<AccountSession>,
    activeSessionId: String?,
    onSwitch: (sessionId: String, accountId: String) -> Unit,
    onAddSession: () -> Unit,
) {
    val p = LocalCodexPalette.current
    ModelsCard {
        Column {
            var rowCount = 0
            sessions.forEach { sess ->
                val isActiveSession = sess.isActive || sess.sessionId == activeSessionId
                val workspaces = sess.workspaces.ifEmpty {
                    listOf(
                        app.codex.protocol.AccountSessionWorkspace(
                            accountId = sess.selectedWorkspaceAccountId.orEmpty(),
                            name = sess.displayName ?: sess.email ?: sess.sessionId.take(8),
                        ),
                    )
                }
                workspaces.forEach { ws ->
                    if (rowCount > 0) ModelsDivider(startIndent = ModelsCardPadding)
                    rowCount++
                    val selected = isActiveSession && (sess.selectedWorkspaceAccountId == null || sess.selectedWorkspaceAccountId == ws.accountId)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !selected) {
                                onSwitch(sess.sessionId, ws.accountId)
                            }
                            .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.Users,
                            contentDescription = null,
                            tint = if (selected) p.accent else p.inkMuted,
                            modifier = Modifier.size(16.dp),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = ws.name?.takeIf { it.isNotBlank() } ?: sess.displayName ?: sess.email ?: tr("个人工作区", "Personal Workspace"),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = p.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = listOfNotNull(
                                sess.email?.takeIf { it.isNotBlank() },
                                ws.kind?.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (selected) {
                            TagPill(tr("当前", "Active"), tone = p.accent)
                        } else {
                            Text(
                                text = tr("切换", "Switch"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.accent,
                            )
                        }
                    }
                }
            }
            if (rowCount > 0) ModelsDivider(startIndent = ModelsCardPadding)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onAddSession)
                    .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Lucide.Plus,
                    contentDescription = null,
                    tint = p.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = tr("添加新的账号会话", "Add Another Account Session"),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = p.accent,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun RateLimitsCard(
    limits: RateLimitSnapshot,
    resetCredits: RateLimitResetCreditsSummary?,
    onConsumeResetCredit: (String?) -> Unit,
    onSendCreditsNudge: () -> Unit,
) {
    val p = LocalCodexPalette.current
    ModelsCard {
        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            limits.primary?.let { w ->
                val pct = w.usedPercent.coerceIn(0, 100)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(tr("短期窗口配额", "Primary Window"), style = MaterialTheme.typography.labelMedium, color = p.inkSecondary)
                        Text(
                            text = buildWindowQuotaLabel(pct, w.resetsAt),
                            style = CodexTabularMonoStyle,
                            color = if (pct >= 85) p.warning else p.ink,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { pct / 100f },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = if (pct >= 85) p.warning else p.accent,
                        trackColor = p.surfaceWell,
                    )
                }
            }
            limits.secondary?.let { w ->
                val pct = w.usedPercent.coerceIn(0, 100)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(tr("周度窗口配额", "Weekly Window"), style = MaterialTheme.typography.labelMedium, color = p.inkSecondary)
                        Text(
                            text = buildWindowQuotaLabel(pct, w.resetsAt),
                            style = CodexTabularMonoStyle,
                            color = if (pct >= 85) p.warning else p.ink,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { pct / 100f },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = if (pct >= 85) p.warning else p.success,
                        trackColor = p.surfaceWell,
                    )
                }
            }
            limits.credits?.let { c ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr("官方额度余额", "Credits Balance"), style = MaterialTheme.typography.labelMedium, color = p.inkSecondary)
                    Text(
                        text = if (c.unlimited) tr("无限制", "Unlimited") else (c.balance ?: "—"),
                        style = CodexTabularMonoStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = p.ink,
                    )
                }
            }
            val quotaHigh = (limits.primary?.usedPercent ?: 0) >= 80 || (limits.secondary?.usedPercent ?: 0) >= 80
            if (limits.spendControlReached == true || quotaHigh) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (limits.spendControlReached == true) {
                            tr("已触及工作区消费上限", "Workspace spend control limit reached")
                        } else {
                            tr("配额接近上限", "Approaching quota limit")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = p.warning,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = tr("申请加额", "Request Credits"),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = p.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onSendCreditsNudge)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            val availCredits = resetCredits?.availableCount ?: 0L
            if (availCredits > 0L) {
                ModelsDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = tr("可用配额重置券：$availCredits", "Rate-Limit Reset Credits: $availCredits"),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = p.ink,
                        )
                        Text(
                            text = tr("可立即重置当前限额窗口", "Immediately resets the active usage window"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                        )
                    }
                    FormActionChip(
                        label = tr("立即使用", "Reset Now"),
                        icon = Lucide.Zap,
                        accent = true,
                        onClick = {
                            val firstId = resetCredits?.credits?.firstOrNull {
                                it.status.equals("available", ignoreCase = true) || it.status.isBlank()
                            }?.id?.takeIf { it.isNotBlank() }
                            onConsumeResetCredit(firstId)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TokenUsageStatsCard(usage: AccountTokenUsageResponse) {
    val p = LocalCodexPalette.current
    val s = usage.summary
    ModelsCard {
        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UsageMetricPill(
                    label = tr("累计 Token", "Lifetime"),
                    value = formatCompactTokens(s.lifetimeTokens ?: 0L),
                    icon = Lucide.Activity,
                    modifier = Modifier.weight(1f),
                )
                UsageMetricPill(
                    label = tr("单日峰值", "Peak Day"),
                    value = formatCompactTokens(s.peakDailyTokens ?: 0L),
                    icon = Lucide.Zap,
                    modifier = Modifier.weight(1f),
                )
                UsageMetricPill(
                    label = tr("连续活跃", "Streak"),
                    value = tr("${s.currentStreakDays ?: 0} 天", "${s.currentStreakDays ?: 0}d"),
                    icon = Lucide.Flame,
                    modifier = Modifier.weight(1f),
                )
            }
            val recent = usage.dailyUsageBuckets.orEmpty().takeLast(7)
            if (recent.isNotEmpty()) {
                val maxTok = recent.maxOf { it.tokens }.coerceAtLeast(1L)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    recent.forEach { bucket ->
                        val frac = (bucket.tokens.toFloat() / maxTok.toFloat()).coerceIn(0.08f, 1f)
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height((28f * frac).dp)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(if (bucket.tokens > 0L) p.accent.copy(alpha = 0.78f) else p.surfaceWell),
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = bucket.startDate.takeLast(2),
                                style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp),
                                color = p.inkMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageMetricPill(
    label: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(p.surfaceWell)
            .border(0.5.dp, p.border, shape)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, null, tint = p.accent, modifier = Modifier.size(11.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = p.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = value,
            style = CodexTabularMonoStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = p.ink,
            maxLines = 1,
        )
    }
}

@Composable
private fun NativeProvidersStrip(
    providers: List<ModelProviderSummary>,
    activeProviderId: String,
    onSelect: (String) -> Unit,
) {
    ModelsCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(ModelsCardPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            providers.forEach { prov ->
                CodexChip(
                    text = prov.name.ifBlank { prov.id },
                    selected = prov.id == activeProviderId,
                    onClick = { onSelect(prov.id) },
                )
            }
        }
    }
}

private fun buildWindowQuotaLabel(usedPercent: Int, resetsAtEpochSec: Long?): String {
    if (resetsAtEpochSec == null || resetsAtEpochSec <= 0L) return "$usedPercent%"
    val nowSec = System.currentTimeMillis() / 1000L
    val deltaSec = (resetsAtEpochSec - nowSec).coerceAtLeast(0L)
    if (deltaSec == 0L) return "$usedPercent%"
    val mins = deltaSec / 60L
    val hours = mins / 60L
    val remMins = mins % 60L
    val resetHint = when {
        hours >= 24L -> tr("${hours / 24L}天${hours % 24L}时后重置", "resets ${hours / 24L}d ${hours % 24L}h")
        hours > 0L -> tr("${hours}时${remMins}分后重置", "resets ${hours}h ${remMins}m")
        else -> tr("${mins.coerceAtLeast(1L)}分后重置", "resets ${mins.coerceAtLeast(1L)}m")
    }
    return "$usedPercent% · $resetHint"
}

private fun formatCompactTokens(tokens: Long): String = when {
    tokens >= 1_000_000_000L -> String.format("%.1fB", tokens / 1_000_000_000.0)
    tokens >= 1_000_000L -> String.format("%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format("%.1fK", tokens / 1_000.0)
    else -> tokens.toString()
}
