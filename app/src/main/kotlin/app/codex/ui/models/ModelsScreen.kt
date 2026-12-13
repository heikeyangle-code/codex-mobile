package app.codex.ui.models

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codex.core.i18n.tr
import app.codex.models.ChannelBApiProtocol
import app.codex.models.ChannelBProviderForm
import app.codex.models.ChannelBRepository
import app.codex.protocol.Account
import app.codex.protocol.ModelInfo
import app.codex.protocol.RateLimitSnapshot
import app.codex.ui.theme.CodexPalette
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2

/**
 * Dual-Channel Models Hub redrawn in editorial `CodexTheme`.
 *
 * - Channel A: Codex Native (zero Node.js, direct ChatGPT OAuth / Device Code / API Key,
 *   official rate limits, native model catalog).
 * - Channel B: Extended Providers (100% lossless form, /models probe, 4-tier catalog silent
 *   enrichment, isolated credentials, lazy loopback /v1/responses SSE gateway).
 */
@Composable
fun CodexModelsScreen(
    controller: CodexModelsController = CodexModelsController.shared,
) {
    val context = LocalContext.current
    val palette = LocalCodexPalette.current
    val ui by controller.state.collectAsStateWithLifecycle()
    val gwState by ChannelBRepository.gatewayState.collectAsStateWithLifecycle()

    var editingProvider by remember { mutableStateOf<Pair<ChannelBProviderForm, String?>?>(null) }
    var showApiKeyDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        controller.refresh(context)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Editorial Segmented Channel Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f),
            ) {
                Row(modifier = Modifier.padding(4.dp)) {
                    ChannelSegmentButton(
                        label = tr("通道 A · Codex 原生", "Channel A · Native"),
                        selected = ui.selectedTab == CodexModelsController.ChannelTab.NativeA,
                        onClick = { controller.selectTab(CodexModelsController.ChannelTab.NativeA) },
                        palette = palette,
                        modifier = Modifier.weight(1f),
                    )
                    ChannelSegmentButton(
                        label = tr("通道 B · 扩展供应商", "Channel B · Extended"),
                        selected = ui.selectedTab == CodexModelsController.ChannelTab.ExtendedB,
                        onClick = { controller.selectTab(CodexModelsController.ChannelTab.ExtendedB) },
                        palette = palette,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            IconButton(onClick = { controller.refresh(context) }) {
                Icon(Lucide.RefreshCw, contentDescription = tr("刷新", "Refresh"), tint = palette.inkSecondary, modifier = Modifier.size(18.dp))
            }
        }

        if (ui.errorMessage != null) {
            BannerCard(
                text = ui.errorMessage!!,
                bg = palette.dangerSoft,
                fg = palette.danger,
                onDismiss = { controller.clearBanner() },
            )
        } else if (ui.statusBanner != null) {
            BannerCard(
                text = ui.statusBanner!!,
                bg = palette.accentSoft,
                fg = palette.accent,
                onDismiss = { controller.clearBanner() },
            )
        }

        when (ui.selectedTab) {
            CodexModelsController.ChannelTab.NativeA -> NativeChannelView(
                ui = ui,
                showApiKeyBox = showApiKeyDialog,
                onToggleApiKeyBox = { showApiKeyDialog = !showApiKeyDialog },
                onChatGptOAuth = { controller.startChatGptOAuth(context) },
                onDeviceCode = { controller.startDeviceCodeLogin() },
                onCancelDeviceCode = { controller.cancelDeviceCodeLogin() },
                onOpenUrl = { controller.openUrlInCustomTab(context, it) },
                onSubmitApiKey = { key ->
                    showApiKeyDialog = false
                    controller.loginWithApiKey(context, key)
                },
                onLogout = { controller.logout(context) },
                onSelectModel = { model -> controller.selectNativeModel(context, model.model) },
                palette = palette,
            )

            CodexModelsController.ChannelTab.ExtendedB -> ExtendedChannelView(
                ui = ui,
                gwState = gwState,
                onAddPreset = { preset -> editingProvider = preset to null },
                onEditProvider = { prov -> editingProvider = prov to prov.id },
                onDeleteProvider = { prov -> controller.deleteChannelBProvider(context, prov.id) },
                onActivateModel = { prov, modelId -> controller.activateChannelBModel(context, prov, modelId) },
                palette = palette,
            )
        }
    }

    val editorTarget = editingProvider
    if (editorTarget != null) {
        ChannelBProviderEditorSheet(
            initialForm = editorTarget.first,
            originalId = editorTarget.second,
            controller = controller,
            onDismiss = {
                controller.clearProbeResults()
                editingProvider = null
            },
            onSave = { form ->
                controller.saveChannelBProvider(context, form, editorTarget.second) {
                    controller.clearProbeResults()
                    editingProvider = null
                }
            },
        )
    }
}

@Composable
private fun ChannelSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    palette: CodexPalette,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (selected) palette.accent else palette.surface,
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) palette.onAccent else palette.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BannerCard(
    text: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = fg,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(tr("知道了", "OK"), color = fg)
            }
        }
    }
}

@Composable
private fun NativeChannelView(
    ui: CodexModelsController.ModelsUiState,
    showApiKeyBox: Boolean,
    onToggleApiKeyBox: () -> Unit,
    onChatGptOAuth: () -> Unit,
    onDeviceCode: () -> Unit,
    onCancelDeviceCode: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSubmitApiKey: (String) -> Unit,
    onLogout: () -> Unit,
    onSelectModel: (ModelInfo) -> Unit,
    palette: CodexPalette,
) {
    val context = LocalContext.current
    var apiKeyDraft by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Account & Sign-in card
        item(key = "account_card") {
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.ShieldCheck, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                            Text(
                                text = tr("OpenAI / ChatGPT 原生账号", "OpenAI / ChatGPT Account"),
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.ink,
                            )
                        }
                        if (ui.account != null) {
                            IconButton(onClick = onLogout, modifier = Modifier.size(28.dp)) {
                                Icon(Lucide.LogOut, contentDescription = tr("退出登录", "Sign out"), tint = palette.inkMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    val accountSummary = when (val a = ui.account) {
                        is Account.Chatgpt -> {
                            val plan = a.planType?.uppercase()?.let { " · $it" }.orEmpty()
                            "${a.email ?: "ChatGPT"}$plan"
                        }
                        is Account.ApiKey -> tr("已使用 OpenAI API Key 登录", "Signed in with OpenAI API Key")
                        is Account.AmazonBedrock -> "Amazon Bedrock"
                        is Account.Gcp -> "Google Cloud Vertex"
                        null -> tr("未登录（零 Node.js 直连官方认证）", "Not signed in (direct zero-Node authentication)")
                    }
                    Text(text = accountSummary, style = MaterialTheme.typography.bodyMedium, color = palette.inkSecondary)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onChatGptOAuth,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                        ) {
                            Icon(Lucide.ExternalLink, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("ChatGPT OAuth 登录", "Sign in with ChatGPT"))
                        }
                        OutlinedButton(onClick = onDeviceCode) {
                            Text(tr("设备码登录", "Device Code"), color = palette.ink)
                        }
                        OutlinedButton(onClick = onToggleApiKeyBox) {
                            Icon(Lucide.KeyRound, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.ink)
                            Spacer(Modifier.width(6.dp))
                            Text("API Key", color = palette.ink)
                        }
                    }

                    if (showApiKeyBox) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = apiKeyDraft,
                                onValueChange = { apiKeyDraft = it },
                                label = { Text("sk-...") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = {
                                    val k = apiKeyDraft
                                    apiKeyDraft = ""
                                    onSubmitApiKey(k)
                                },
                                enabled = apiKeyDraft.isNotBlank(),
                            ) {
                                Text(tr("保存", "Save"))
                            }
                        }
                    }

                    ui.deviceCode?.let { dc ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surfaceRaised,
                            border = BorderStroke(1.dp, palette.accent),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = tr("在浏览器输入设备验证码：", "Enter this device code in your browser:"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.inkSecondary,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = dc.userCode,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.accent,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("code", dc.userCode))
                                        }) {
                                            Icon(Lucide.Copy, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.ink)
                                            Spacer(Modifier.width(4.dp))
                                            Text(tr("复制", "Copy"), color = palette.ink)
                                        }
                                        Button(onClick = { onOpenUrl(dc.verificationUrl) }) {
                                            Text(tr("打开验证页", "Open"))
                                        }
                                    }
                                }
                                TextButton(onClick = onCancelDeviceCode) {
                                    Text(tr("取消", "Cancel"), color = palette.inkMuted)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Official Rate Limits & Quotas card
        ui.rateLimits?.let { limits ->
            if (limits.primary != null || limits.secondary != null || limits.credits != null) {
                item(key = "rate_limits") {
                    RateLimitQuotaCard(limits = limits, palette = palette)
                }
            }
        }

        // Native Models list
        item(key = "native_models_header") {
            Text(
                text = tr("可用原生模型（${ui.nativeModels.size}）", "Native Codex Models (${ui.nativeModels.size})"),
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (ui.nativeModels.isEmpty()) {
            item(key = "native_empty") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = tr(
                            "登录 ChatGPT 或配置 OpenAI API Key 后，这里将实时展示官方 model/list 模型与推理档位。",
                            "Sign in with ChatGPT or an OpenAI API Key to load official models and reasoning efforts.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSecondary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(ui.nativeModels, key = { it.id }) { model ->
                val isSelected = ui.activeModelId == model.model && ui.activeProviderId == "openai"
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) palette.accentSoft else palette.surface,
                    border = BorderStroke(1.dp, if (isSelected) palette.accent else palette.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectModel(model) },
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(text = model.label, style = MaterialTheme.typography.titleMedium, color = palette.ink)
                                if (model.supportsVision) {
                                    TagChip(text = tr("视觉", "Vision"), palette = palette)
                                }
                                if (model.isDefault) {
                                    TagChip(text = tr("推荐", "Default"), palette = palette)
                                }
                            }
                            if (model.description.isNotBlank()) {
                                Text(
                                    text = model.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.inkSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = model.model,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.inkMuted,
                            )
                        }
                        if (isSelected) {
                            Icon(Lucide.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RateLimitQuotaCard(limits: RateLimitSnapshot, palette: CodexPalette) {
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
                text = tr("官方额度与速率限制", "Official Quotas & Rate Limits"),
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink,
            )
            limits.primary?.let { win ->
                QuotaRow(
                    label = tr("5 小时窗口", "Primary Window"),
                    usedPercent = win.usedPercent,
                    palette = palette,
                )
            }
            limits.secondary?.let { win ->
                QuotaRow(
                    label = tr("周额度窗口", "Weekly Window"),
                    usedPercent = win.usedPercent,
                    palette = palette,
                )
            }
            limits.credits?.balance?.let { bal ->
                Text(
                    text = tr("可用余额：$bal", "Credits balance: $bal"),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkSecondary,
                )
            }
        }
    }
}

@Composable
private fun QuotaRow(label: String, usedPercent: Int, palette: CodexPalette) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = palette.inkSecondary)
            Text(text = "${usedPercent.coerceIn(0, 100)}%", style = MaterialTheme.typography.labelSmall, color = palette.ink)
        }
        LinearProgressIndicator(
            progress = { (usedPercent.coerceIn(0, 100)) / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = if (usedPercent >= 85) palette.danger else palette.accent,
            trackColor = palette.surfaceRaised,
        )
    }
}

@Composable
private fun ExtendedChannelView(
    ui: CodexModelsController.ModelsUiState,
    gwState: ChannelBRepository.GatewayState,
    onAddPreset: (ChannelBProviderForm) -> Unit,
    onEditProvider: (ChannelBProviderForm) -> Unit,
    onDeleteProvider: (ChannelBProviderForm) -> Unit,
    onActivateModel: (ChannelBProviderForm, String) -> Unit,
    palette: CodexPalette,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Isolated loopback SSE gateway status + quick presets
        item(key = "gw_status") {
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Sparkles, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                            Text(
                                text = tr("本地 /v1/responses SSE 翻译网关", "Loopback /v1/responses SSE Gateway"),
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.ink,
                            )
                        }
                        TagChip(
                            text = if (gwState.running && gwState.port != null) "127.0.0.1:${gwState.port}" else tr("按需待命", "On-Demand"),
                            palette = palette,
                        )
                    }
                    Text(
                        text = tr(
                            "凭据独立存储于 ~/.codex/channel-b/，自动探测端点并静默补全模型能力，保存后自动热同步至 config.toml。",
                            "Isolated credentials in ~/.codex/channel-b/, live /models discovery with silent capability enrichment and automatic config.toml sync.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSecondary,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onAddPreset(ChannelBProviderForm()) },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                        ) {
                            Icon(Lucide.Plus, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("添加供应商", "Add Provider"))
                        }
                        PresetChip("Anthropic") {
                            onAddPreset(
                                ChannelBProviderForm(
                                    id = "anthropic",
                                    name = "Anthropic",
                                    api = ChannelBApiProtocol.AnthropicMessages.wireId,
                                    baseUrl = "https://api.anthropic.com",
                                ),
                            )
                        }
                        PresetChip("Gemini") {
                            onAddPreset(
                                ChannelBProviderForm(
                                    id = "gemini",
                                    name = "Google Gemini",
                                    api = ChannelBApiProtocol.GoogleGenerativeAI.wireId,
                                    baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                                ),
                            )
                        }
                        PresetChip("DeepSeek") {
                            onAddPreset(
                                ChannelBProviderForm(
                                    id = "deepseek",
                                    name = "DeepSeek",
                                    api = ChannelBApiProtocol.OpenAICompletions.wireId,
                                    baseUrl = "https://api.deepseek.com/v1",
                                ),
                            )
                        }
                        PresetChip("OpenRouter") {
                            onAddPreset(
                                ChannelBProviderForm(
                                    id = "openrouter",
                                    name = "OpenRouter",
                                    api = ChannelBApiProtocol.OpenAICompletions.wireId,
                                    baseUrl = "https://openrouter.ai/api/v1",
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (ui.channelBProviders.isEmpty()) {
            item(key = "cb_empty") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = tr(
                            "尚未配置扩展供应商。点击上方预设或「添加供应商」，填入 Base URL 与 API Key 即可一键拉取全部模型并自动补全推理/视觉/上下文窗口能力。",
                            "No extended providers yet. Tap a preset or Add Provider, enter Base URL and API Key, and probe /models with automatic capability enrichment.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSecondary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(ui.channelBProviders, key = { it.id }) { prov ->
                val proto = ChannelBApiProtocol.fromWire(prov.api)
                val codexId = ChannelBRepository.codexProviderIdFor(prov.id)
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = prov.name.ifBlank { prov.id },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = palette.ink,
                                    )
                                    TagChip(
                                        text = if (proto.requiresGateway) tr("SSE 网关", "SSE Gateway") else tr("直连 Responses", "Direct"),
                                        palette = palette,
                                    )
                                }
                                Text(
                                    text = "${proto.wireId} · ${prov.baseUrl}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row {
                                IconButton(onClick = { onEditProvider(prov) }) {
                                    Icon(Lucide.Pencil, contentDescription = tr("编辑", "Edit"), tint = palette.inkSecondary, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onDeleteProvider(prov) }) {
                                    Icon(Lucide.Trash2, contentDescription = tr("删除", "Delete"), tint = palette.danger, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        if (prov.models.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                prov.models.forEach { m ->
                                    val active = ui.activeProviderId == codexId && ui.activeModelId == m.id
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (active) palette.accentSoft else palette.surfaceRaised,
                                        border = BorderStroke(1.dp, if (active) palette.accent else palette.border),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onActivateModel(prov, m.id) },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = m.displayName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    color = palette.ink,
                                                )
                                                val meta = buildList {
                                                    if (m.contextWindow.isNotBlank()) add("${m.contextWindow} ctx")
                                                    if (m.reasoning) add(tr("推理", "Reasoning"))
                                                    if (m.acceptsImages) add(tr("视觉", "Vision"))
                                                }.joinToString(" · ")
                                                if (meta.isNotEmpty()) {
                                                    Text(text = meta, style = MaterialTheme.typography.labelSmall, color = palette.inkMuted)
                                                }
                                            }
                                            if (active) {
                                                Icon(Lucide.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                            } else {
                                                Icon(Lucide.Cpu, contentDescription = null, tint = palette.inkMuted, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetChip(label: String, onClick: () -> Unit) {
    val palette = LocalCodexPalette.current
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = palette.ink)
    }
}

@Composable
private fun TagChip(text: String, palette: CodexPalette) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = palette.surfaceRaised,
        border = BorderStroke(1.dp, palette.border),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = palette.inkSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
