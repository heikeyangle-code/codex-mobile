package app.codex.ui.models

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import app.codex.models.ChannelBCatalog
import app.codex.models.ChannelBGatewayClient
import app.codex.models.ChannelBProviderForm
import app.codex.models.ChannelBRepository
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import kotlinx.coroutines.launch

/**
 * Provider Connect & Detail Sheet (full 1:1 port of `pi-android` `ProviderConnectSheet.kt` into `CodexTheme`):
 *  1. Identity Header: monogram avatar, provider title, connection badge, provider ID, model count.
 *  2. OAuth / Subscription Login Card (for all Pi-AI OAuth providers: Anthropic, GitHub Copilot,
 *     OpenAI Codex, OpenRouter, Kimi Coding, xAI, Meta, etc.) with auto browser open, copyable
 *     device code, interactive text/select prompt submission, and clean cancel on dismiss.
 *  3. API Key Card (built-in Pi-AI providers save directly into `<codexHome>/channel-b/auth.json`
 *     with `$ENV_VAR`/`!cmd` support; custom providers edit Base URL + API Key cleanly).
 *  4. Advanced Actions: Fetch `/models` (via gateway or direct probe), Full Config / `models.json`
 *     override, Sign Out / Clear Auth, and Delete Custom Config with confirmation.
 *  5. Complete searchable Provider Model Catalog (all live Pi-AI catalog models + custom models)
 *     with capability/pricing badges and race-free 1-tap activation!
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexProviderDetailSheet(
    facts: ProviderFacts,
    piModelsForProvider: List<ChannelBGatewayClient.PiModelSnapshot>,
    oauthSession: ChannelBGatewayClient.PiOAuthSession?,
    activeCodexProviderId: String,
    activeModelId: String,
    codexIdFor: (String) -> String,
    onDismiss: () -> Unit,
    onStartOAuth: (String) -> Unit,
    onSubmitOAuthPrompt: (String) -> Unit,
    onCancelOAuth: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSavePiApiKey: (String, String, (Boolean, String) -> Unit) -> Unit,
    onLogoutPiProvider: (String, (Boolean, String) -> Unit) -> Unit,
    onSaveForm: (ChannelBProviderForm, String?) -> Unit,
    onDeleteProvider: (String) -> Unit,
    onActivatePiModel: (String, String, String) -> Unit,
    onSaveAndActivateFormModel: (ChannelBProviderForm, String?, String) -> Unit,
    onEditFullForm: (ChannelBProviderForm, Boolean) -> Unit,
) {
    val p = LocalCodexPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val starterForm = remember(facts.id, facts.form, facts.baseUrl, facts.api) {
        facts.form ?: facts.preset?.toStarterForm() ?: ChannelBProviderForm(
            id = facts.id,
            name = facts.title,
            baseUrl = facts.baseUrl.orEmpty(),
            api = facts.api,
        )
    }

    val isBuiltinPi = facts.builtin && facts.piSnapshot != null
    var apiKey by remember(facts.id, starterForm.apiKey, isBuiltinPi) {
        mutableStateOf(if (isBuiltinPi) "" else starterForm.apiKey)
    }
    var baseUrl by remember(facts.id, starterForm.baseUrl) { mutableStateOf(starterForm.baseUrl) }
    var oauthPromptInput by remember(facts.id, oauthSession?.prompt?.message) { mutableStateOf("") }
    var modelQuery by remember(facts.id) { mutableStateOf("") }
    var note by remember(facts.id) { mutableStateOf<String?>(null) }
    var noteIsError by remember(facts.id) { mutableStateOf(false) }
    var savingKey by remember(facts.id) { mutableStateOf(false) }
    var probing by remember(facts.id) { mutableStateOf(false) }
    var probedBatch by remember(facts.id) { mutableStateOf<Pair<String, List<ChannelBCatalog.ProbedModel>>?>(null) }
    var confirmDelete by remember(facts.id) { mutableStateOf(false) }
    var confirmLogout by remember(facts.id) { mutableStateOf(false) }

    val activeOAuth = oauthSession?.takeIf { it.providerId.equals(facts.id, ignoreCase = true) }

    DisposableEffect(facts.id) {
        onDispose {
            if (activeOAuth != null && activeOAuth.status !in setOf("completed", "failed", "cancelled")) {
                onCancelOAuth()
            }
        }
    }

    val codexProvId = remember(facts.id) { codexIdFor(facts.id) }
    val allModels = remember(piModelsForProvider, starterForm, facts.title) {
        val out = LinkedHashMap<String, ModelFacts>()
        piModelsForProvider.forEach { pm ->
            out[pm.id.lowercase()] = pm.toModelFacts(facts.title, facts.form)
        }
        starterForm.models.forEach { mf ->
            val k = mf.id.lowercase()
            if (k !in out) out[k] = mf.toModelFacts(starterForm)
        }
        out.values.toList()
    }
    val filteredModels = remember(allModels, modelQuery) {
        allModels.filter { matches(modelQuery, it.title, it.id) }
    }

    fun readClipboard(): String {
        val cm = context.getSystemService(ClipboardManager::class.java)
        return cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        noteIsError = false
        note = tr("已复制到剪贴板。", "Copied to clipboard.")
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (activeOAuth != null) onCancelOAuth()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = p.bg,
        contentColor = p.ink,
        shape = codexSquircle(CodexRadii.Sheet),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f),
            contentPadding = PaddingValues(top = 2.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Identity Header
            item(key = "head") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ModelsPageHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ProviderAvatar(facts.id, facts.title, size = 48.dp, active = facts.isActiveProvider)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = facts.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ConnectionPill(facts.connection)
                            TagPill(facts.id)
                            if (allModels.isNotEmpty()) {
                                Text(
                                    text = tr("${allModels.size} 模型", "${allModels.size} models"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.inkMuted,
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(p.surfaceWell)
                            .clickable {
                                if (activeOAuth != null) onCancelOAuth()
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.X, tr("关闭", "Close"), tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                    }
                }
            }

            // Status / error banner
            note?.let { msg ->
                item(key = "note") {
                    FormBanner(
                        text = msg,
                        tone = if (noteIsError) p.danger else p.success,
                        icon = if (noteIsError) Lucide.X else Lucide.Check,
                        onDismiss = { note = null },
                        modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                    )
                }
            }

            // 2. OAuth / Subscription Login Card (1:1 Pi-AI OAuth support!)
            if (facts.offersSubscription || facts.offersWebLogin) {
                item(key = "oauth_card") {
                    val isSub = facts.offersSubscription
                    ModelsCard(accent = activeOAuth != null || (facts.configured && facts.usingOAuth)) {
                        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (facts.usingOAuth) p.accentSoft else p.surfaceWell),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isSub) Lucide.ShieldCheck else Lucide.Globe,
                                        contentDescription = null,
                                        tint = if (facts.usingOAuth) p.accent else p.inkSecondary,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = facts.oauthLabel.ifBlank {
                                                if (isSub) tr("订阅账号登录", "Subscription Sign-In")
                                                else tr("OAuth 网页登录", "OAuth Web Sign-In")
                                            },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = p.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        TagPill(
                                            text = if (isSub) tr("订阅账号", "Subscription") else tr("网页授权", "OAuth"),
                                            tone = if (facts.usingOAuth) p.accent else null,
                                        )
                                    }
                                    Text(
                                        text = if (facts.usingOAuth) {
                                            facts.signedInLabel.ifBlank {
                                                tr("已通过账号授权连接，令牌由 Pi-AI 引擎自动刷新", "Connected via account OAuth; tokens refresh automatically")
                                            }
                                        } else {
                                            tr("在浏览器中授权登录，无需手动复制 API Key", "Authorize in browser — no manual API key required")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                    )
                                }
                            }

                            if (activeOAuth == null) {
                                PrimaryAction(
                                    text = when {
                                        facts.usingOAuth -> tr("重新授权登录", "Re-authorize Account")
                                        isSub -> tr("用订阅账号登录", "Sign in with Subscription")
                                        else -> tr("通过网页授权登录", "Sign in via Browser")
                                    },
                                    fullWidth = true,
                                    onClick = { onStartOAuth(facts.id) },
                                )
                            } else {
                                OAuthLiveProgressPanel(
                                    session = activeOAuth,
                                    promptInput = oauthPromptInput,
                                    onPromptInput = { oauthPromptInput = it },
                                    onPastePrompt = {
                                        val pasted = readClipboard()
                                        if (pasted.isNotEmpty()) oauthPromptInput = pasted
                                    },
                                    onCopy = { copyToClipboard("oauth_code", it) },
                                    onOpenUrl = onOpenUrl,
                                    onSubmitPrompt = { valToSend ->
                                        onSubmitOAuthPrompt(valToSend)
                                        oauthPromptInput = ""
                                    },
                                    onCancel = onCancelOAuth,
                                    onRetry = { onStartOAuth(facts.id) },
                                )
                            }
                        }
                    }
                }
            }

            // 3. API Key / Quick Endpoint Card
            if (facts.offersApiKey || !isBuiltinPi) {
                item(key = "api_key_card") {
                    ModelsCard(accent = !facts.configured && !facts.supportsOAuth) {
                        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Lucide.KeyRound, null, tint = p.accent, modifier = Modifier.size(16.dp))
                                Text(
                                    text = if (isBuiltinPi) {
                                        "API Key" // i18n-ok
                                    } else if (facts.configured) {
                                        tr("自定义端点与凭据", "Endpoint & Credentials")
                                    } else {
                                        tr("快速接入 ${facts.title}", "Quick Connect ${facts.title}")
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = p.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                when {
                                    facts.configured && facts.source == "stored" && !facts.usingOAuth ->
                                        TagPill(tr("已存 auth.json", "auth.json"), tone = p.success)
                                    facts.configured && facts.source == "environment" ->
                                        TagPill(tr("环境变量", "Env"), tone = p.success)
                                    facts.configured && facts.source == "models.json" ->
                                        TagPill("models.json", tone = p.success) // i18n-ok
                                }
                            }

                            if (!isBuiltinPi) {
                                LabeledField(
                                    label = "Base URL", // i18n-ok
                                    value = baseUrl,
                                    placeholder = facts.preset?.defaultBaseUrl ?: "https://api.example.com/v1",
                                    clearable = true,
                                ) { baseUrl = it }
                            }

                            LabeledField(
                                label = if (!isBuiltinPi && facts.preset?.requiresApiKey == false) {
                                    tr("API Key（本地服务可留空）", "API Key (optional for local server)")
                                } else if (isBuiltinPi && facts.configured && !facts.usingOAuth) {
                                    tr("更新 API Key（支持 \$ENV_VAR / !cmd）", "Replace API Key (\$ENV_VAR / !cmd supported)")
                                } else {
                                    tr("API Key（支持 \$ENV_VAR / !cmd）", "API Key (\$ENV_VAR / !cmd supported)")
                                },
                                value = apiKey,
                                placeholder = if (isBuiltinPi && facts.configured) {
                                    tr("已配置；粘贴新 Key 将覆盖现有凭据", "Configured; paste new key to overwrite")
                                } else {
                                    tr("粘贴 API Key", "Paste API Key")
                                },
                                secret = true,
                                labelTrailing = {
                                    FormActionChip(
                                        label = tr("粘贴", "Paste"),
                                        icon = Lucide.Copy,
                                        onClick = {
                                            val pasted = readClipboard()
                                            if (pasted.isNotEmpty()) apiKey = pasted
                                        },
                                    )
                                },
                            ) { apiKey = it }

                            PrimaryAction(
                                text = when {
                                    savingKey -> tr("保存中…", "Saving…")
                                    isBuiltinPi && facts.configured && !facts.usingOAuth -> tr("更新 API Key", "Update API Key")
                                    isBuiltinPi -> tr("保存 API Key", "Save API Key")
                                    facts.configured -> tr("保存更新", "Save Changes")
                                    else -> tr("保存并连接", "Save & Connect")
                                },
                                enabled = !savingKey && (!isBuiltinPi || apiKey.isNotBlank()),
                                fullWidth = true,
                                onClick = {
                                    if (isBuiltinPi) {
                                        savingKey = true
                                        onSavePiApiKey(facts.id, apiKey.trim()) { ok, msg ->
                                            savingKey = false
                                            noteIsError = !ok
                                            note = msg
                                            if (ok) apiKey = ""
                                        }
                                    } else {
                                        val nextForm = starterForm.copy(
                                            baseUrl = baseUrl.trim(),
                                            apiKey = apiKey.trim(),
                                        )
                                        when (val res = nextForm.toJson()) {
                                            is ChannelBProviderForm.SaveResult.Invalid -> {
                                                noteIsError = true
                                                note = res.message
                                            }
                                            is ChannelBProviderForm.SaveResult.Ok -> {
                                                onSaveForm(nextForm, if (facts.form != null) facts.id else null)
                                                noteIsError = false
                                                note = tr("已保存至 models.json 并同步网关。", "Saved to models.json and synced to gateway.")
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // 4. Advanced Actions Row (Fetch /models, Override / Full Config, Sign Out, Delete)
            item(key = "actions") {
                ModelsCard {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FormActionChip(
                                label = if (probing) tr("探测中…", "Probing…") else tr("拉取 /models", "Fetch /models"),
                                icon = Lucide.RefreshCw,
                                accent = true,
                                loading = probing,
                                onClick = {
                                    val url = baseUrl.trim().ifBlank { facts.baseUrl.orEmpty() }
                                    if (url.isEmpty()) {
                                        noteIsError = true
                                        note = tr("请先填写 Base URL。", "Enter a Base URL first.")
                                        return@FormActionChip
                                    }
                                    probing = true
                                    note = null
                                    scope.launch {
                                        ChannelBRepository.probeProviderModels(
                                            context = context,
                                            form = starterForm.copy(
                                                baseUrl = url,
                                                apiKey = apiKey.trim().ifBlank { starterForm.apiKey },
                                            ),
                                        ).onSuccess { res ->
                                            probing = false
                                            if (res.models.isEmpty()) {
                                                noteIsError = true
                                                note = tr("端点返回 0 个模型，请点击「高级配置」手动添加。", "Endpoint returned 0 models. Tap Full Config to add manually.")
                                            } else {
                                                probedBatch = res.endpoint to res.models
                                            }
                                        }.onFailure { err ->
                                            probing = false
                                            noteIsError = true
                                            note = err.message ?: tr("探测失败", "Probe failed")
                                        }
                                    }
                                },
                            )
                            FormActionChip(
                                label = if (facts.overridesBuiltin || facts.form != null) {
                                    tr("编辑端点 / compat", "Edit Endpoint / compat")
                                } else {
                                    tr("自定义端点 / compat", "Override Endpoint")
                                },
                                icon = Lucide.Pencil,
                                onClick = {
                                    onEditFullForm(
                                        starterForm.copy(
                                            baseUrl = baseUrl.trim().ifBlank { facts.baseUrl.orEmpty() },
                                            apiKey = apiKey.trim().ifBlank { starterForm.apiKey },
                                        ),
                                        facts.form == null,
                                    )
                                },
                            )
                        }

                        val canLogout = facts.source == "stored" || (facts.configured && facts.usingOAuth)
                        if (canLogout) {
                            ModelsDivider(startIndent = ModelsCardPadding)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { confirmLogout = true }
                                    .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Lucide.LogOut, null, tint = p.danger, modifier = Modifier.size(16.dp))
                                Text(
                                    text = if (facts.usingOAuth) tr("退出账号登录", "Sign Out of Account") else tr("移除已保存的 API Key", "Remove Saved API Key"),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = p.danger,
                                )
                            }
                        }

                        if (facts.form != null) {
                            ModelsDivider(startIndent = ModelsCardPadding)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { confirmDelete = true }
                                    .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Lucide.Trash2, null, tint = p.danger, modifier = Modifier.size(16.dp))
                                Text(
                                    text = if (facts.builtin) {
                                        tr("移除 models.json 端点覆盖", "Remove models.json Override")
                                    } else {
                                        tr("删除此自定义供应商", "Delete Custom Provider")
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = p.danger,
                                )
                            }
                        }
                    }
                }
            }

            // 5. Full Provider Model Catalog
            item(key = "models_header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModelsSectionLabel(
                        text = tr("模型目录（${allModels.size}）", "Models (${allModels.size})"),
                        subtitle = if (!facts.configured) {
                            tr("先在上方登录账号或保存 API Key，即可一键激活以下模型", "Sign in or save an API key above to activate any model below")
                        } else {
                            tr("点任意模型立即激活并路由至 Codex 全套工具链", "Tap any model to activate with full Codex tool support")
                        },
                    )
                    if (allModels.size >= 5) {
                        CodexSearchField(
                            value = modelQuery,
                            onValueChange = { modelQuery = it },
                            placeholder = tr("搜索模型…", "Search models…"),
                            modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                        )
                    }
                }
            }

            if (filteredModels.isEmpty()) {
                item(key = "models_empty") {
                    ModelsCard {
                        Text(
                            text = if (allModels.isEmpty()) {
                                tr("暂无模型。点击上方「拉取 /models」一键导入，或进入「自定义端点」手动添加。", "No models yet. Tap Fetch /models above or open Override Endpoint to add one.")
                            } else {
                                tr("没有匹配「${modelQuery.trim()}」的模型。", "No models matching \"${modelQuery.trim()}\".")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            modifier = Modifier.padding(ModelsCardPadding),
                        )
                    }
                }
            } else {
                item(key = "models_card") {
                    ModelsCard {
                        Column {
                            filteredModels.forEachIndexed { idx, m ->
                                if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                val isCurrent = activeModelId == m.id &&
                                    (activeCodexProviderId.equals(codexProvId, ignoreCase = true) ||
                                        activeCodexProviderId.equals(facts.id, ignoreCase = true))
                                val canClick = facts.configured || (!isBuiltinPi && (apiKey.isNotBlank() || facts.preset?.requiresApiKey == false))
                                ModelRow(
                                    model = m,
                                    current = isCurrent,
                                    selected = isCurrent,
                                    onClick = if (canClick) {
                                        {
                                            if (isBuiltinPi || facts.configured && facts.form == null) {
                                                onActivatePiModel(facts.id, facts.title, m.id)
                                            } else {
                                                val effectiveForm = starterForm.copy(
                                                    baseUrl = baseUrl.trim(),
                                                    apiKey = apiKey.trim(),
                                                )
                                                val needsSave = facts.form == null ||
                                                    apiKey.trim() != starterForm.apiKey ||
                                                    baseUrl.trim() != starterForm.baseUrl
                                                if (needsSave) {
                                                    onSaveAndActivateFormModel(
                                                        effectiveForm,
                                                        if (facts.form != null) facts.id else null,
                                                        m.id,
                                                    )
                                                } else {
                                                    onActivatePiModel(facts.id, facts.title, m.id)
                                                }
                                            }
                                            onDismiss()
                                        }
                                    } else {
                                        {
                                            noteIsError = true
                                            note = tr("请先在上方完成账号登录或保存 API Key。", "Please sign in or save an API key above first.")
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    probedBatch?.let { (endpoint, list) ->
        val existingIds = remember(starterForm.models) { starterForm.models.map { it.id.trim() }.toSet() }
        CodexProbeModelsSheet(
            endpoint = endpoint,
            models = list,
            existingIds = existingIds,
            onDismiss = { probedBatch = null },
            onConfirm = { picked ->
                val merged = ChannelBProviderForm.mergeProbedModels(starterForm.models, picked.map { it.toModelForm() })
                val updatedForm = starterForm.copy(
                    baseUrl = baseUrl.trim().ifBlank { facts.baseUrl.orEmpty() },
                    apiKey = apiKey.trim().ifBlank { starterForm.apiKey },
                    models = merged,
                )
                onSaveForm(updatedForm, if (facts.form != null) facts.id else null)
                probedBatch = null
                noteIsError = false
                note = tr("已导入 ${picked.size} 个模型并保存。", "Imported ${picked.size} model(s) and saved.")
            },
        )
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            containerColor = p.surfaceElevated,
            titleContentColor = p.ink,
            textContentColor = p.inkSecondary,
            title = { Text(tr("清除「${facts.title}」的登录凭据？", "Clear credentials for \"${facts.title}\"?")) },
            text = { Text(tr("将从 channel-b/auth.json 移除该供应商的 OAuth 令牌或 API Key。", "Removes this provider's OAuth token or API key from channel-b/auth.json.")) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLogout = false
                        onLogoutPiProvider(facts.id) { ok, msg ->
                            noteIsError = !ok
                            note = msg
                        }
                    },
                ) { Text(tr("清除", "Clear"), color = p.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text(tr("取消", "Cancel"), color = p.inkSecondary) }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = p.surfaceElevated,
            titleContentColor = p.ink,
            textContentColor = p.inkSecondary,
            title = { Text(tr("删除供应商配置「${facts.title}」？", "Delete config for \"${facts.title}\"?")) },
            text = { Text(tr("将移除此供应商在 models.json 与 config.toml 中的自定义条目。", "Removes this provider's custom entry from models.json and config.toml.")) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDeleteProvider(facts.id)
                        if (!facts.builtin) onDismiss()
                    },
                ) { Text(tr("删除", "Delete"), color = p.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(tr("取消", "Cancel"), color = p.inkSecondary) }
            },
        )
    }
}

@Composable
private fun OAuthLiveProgressPanel(
    session: ChannelBGatewayClient.PiOAuthSession,
    promptInput: String,
    onPromptInput: (String) -> Unit,
    onPastePrompt: () -> Unit,
    onCopy: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onSubmitPrompt: (String) -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
) {
    val p = LocalCodexPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.surfaceWell)
            .border(0.5.dp, if (session.status == "failed") p.danger.copy(alpha = 0.5f) else p.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (session.status !in setOf("failed", "cancelled", "completed")) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = p.accent,
                )
            }
            Text(
                text = session.error
                    ?: session.message.ifBlank { tr("等待浏览器完成授权…", "Waiting for browser authorization…") },
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = if (session.status == "failed") p.danger else p.ink,
                modifier = Modifier.weight(1f),
            )
        }

        session.instructions?.takeIf { it.isNotBlank() }?.let { ins ->
            Text(text = ins, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
        }

        session.deviceCode?.takeIf { it.isNotBlank() }?.let { code ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(p.accentSoft)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = code,
                    style = CodexTabularMonoStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    color = p.accent,
                    modifier = Modifier.weight(1f),
                )
                FormActionChip(
                    label = tr("复制验证码", "Copy Code"),
                    icon = Lucide.Copy,
                    accent = true,
                    onClick = { onCopy(code) },
                )
            }
        }

        val url = session.url ?: session.verificationUri
        if (!url.isNullOrBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormActionChip(
                    label = tr("打开验证页", "Open Browser"),
                    icon = Lucide.ExternalLink,
                    accent = true,
                    onClick = { onOpenUrl(url) },
                )
                FormActionChip(
                    label = tr("复制链接", "Copy Link"),
                    icon = Lucide.Copy,
                    onClick = { onCopy(url) },
                )
            }
        }

        session.prompt?.let { pr ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = pr.message.ifBlank { tr("请输入授权码或回调链接：", "Enter authorization code or callback URL:") },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                )
                if (pr.type == "select" && pr.options.isNotEmpty()) {
                    pr.options.forEach { opt ->
                        SecondaryAction(
                            text = opt.label,
                            fullWidth = true,
                            onClick = { onSubmitPrompt(opt.id) },
                        )
                    }
                } else {
                    CodexInsetField(
                        value = promptInput,
                        onValueChange = onPromptInput,
                        placeholder = pr.placeholder.ifBlank { tr("粘贴授权码或回调 URL", "Paste code or callback URL") },
                        trailing = {
                            FormActionChip(
                                label = tr("粘贴", "Paste"),
                                icon = Lucide.Copy,
                                onClick = onPastePrompt,
                            )
                        },
                    )
                    PrimaryAction(
                        text = tr("提交授权信息", "Submit"),
                        fullWidth = true,
                        enabled = promptInput.isNotBlank(),
                        onClick = { onSubmitPrompt(promptInput.trim()) },
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (session.status == "failed" || session.status == "cancelled") {
                PrimaryAction(
                    text = tr("重试登录", "Retry"),
                    modifier = Modifier.weight(1f),
                    onClick = onRetry,
                )
            }
            SecondaryAction(
                text = tr("取消", "Cancel"),
                modifier = Modifier.weight(1f),
                onClick = onCancel,
            )
        }
    }
}
