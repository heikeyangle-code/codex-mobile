package app.codex.ui.models

import android.content.ClipboardManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.models.ChannelBCatalog
import app.codex.models.ChannelBEndpointProber
import app.codex.models.ChannelBProviderForm
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.X
import kotlinx.coroutines.launch

private sealed interface ModelEditTarget {
    data object New : ModelEditTarget
    data class Existing(val index: Int) : ModelEditTarget
}

/**
 * Full lossless Channel B Provider Configuration Form Sheet:
 *  1. Endpoint & Protocol (Provider ID validation, Display Name, Base URL + Paste, API protocol chips + custom ID)
 *  2. Credentials & Headers (API Key + Paste + eye toggle, Extra Headers validation, Authorization Bearer switch)
 *  3. Collapsible Compatibility (`compat` thinkingFormat, maxTokensField, tri-state flags, lossless `extra`)
 *  4. Models list (`Fetch` live `/models` probe + silent existing model enrichment, `Add`, search filter, dedicated single-model editor)
 *  5. Sticky bottom action bar (Delete with confirm dialog, Cancel, Save)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexProviderFormSheet(
    initial: ChannelBProviderForm,
    isNew: Boolean,
    existingCustomIds: Set<String>,
    onDismiss: () -> Unit,
    onSave: (ChannelBProviderForm, String?) -> Unit,
    onDelete: ((String) -> Unit)? = null,
) {
    val p = LocalCodexPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var f by remember(initial) { mutableStateOf(initial) }
    var error by remember(initial) { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editingModel by remember(initial) { mutableStateOf<ModelEditTarget?>(null) }
    var modelSearch by remember(initial) { mutableStateOf("") }
    var providerCompatOpen by remember(initial) { mutableStateOf(initial.compat.hasUiFields) }
    var probing by remember(initial) { mutableStateOf(false) }
    var probeError by remember(initial) { mutableStateOf<String?>(null) }
    var probeNotice by remember(initial) { mutableStateOf<String?>(null) }
    var probeResult by remember(initial) { mutableStateOf<Pair<String, List<ChannelBCatalog.ProbedModel>>?>(null) }

    val builtinIds = remember { BUILTIN_PRESET_BY_ID.keys }
    val idCheck = if (isNew) checkNewProviderId(f.id, existingCustomIds, builtinIds) else IdCheck.Ok
    val activeId = (if (isNew) f.id else initial.id).trim()
    val presetHint = BUILTIN_PRESET_BY_ID[activeId.lowercase()]
    val headersInvalid = remember(f.headersText) {
        f.headersText.isNotBlank() && ChannelBProviderForm.parseHeaders(f.headersText) == null
    }

    fun readClipboard(): String {
        val cm = context.getSystemService(ClipboardManager::class.java)
        return cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = p.bg,
        contentColor = p.ink,
        shape = codexSquircle(CodexRadii.Sheet),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 2.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ModelsPageHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isNew) tr("添加扩展供应商", "Add Extended Provider")
                            else tr("编辑供应商：${initial.name.ifBlank { initial.id }}", "Edit Provider: ${initial.name.ifBlank { initial.id }}"),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = tr("独立存储于 channel-b/providers.json 并自动热同步至 config.toml", "Stored in channel-b/providers.json & hot-synced to config.toml"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(p.surfaceWell)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.X, tr("关闭", "Close"), tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                    }
                }

                // 1. Endpoint & Protocol
                ModelsSectionLabel(tr("基本信息与端点", "Endpoint & Protocol"))
                ModelsCard {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (isNew) {
                            LabeledField(
                                label = tr("供应商 ID", "Provider ID"),
                                value = f.id,
                                placeholder = tr("例如 deepseek、my-proxy（字母/数字/-/_）", "e.g. deepseek, my-proxy"),
                                keyboardType = KeyboardType.Ascii,
                                clearable = true,
                                error = if (idCheck == IdCheck.AlreadyCustom) {
                                    tr("已存在「${f.id.trim()}」，请直接编辑它。", "Provider \"${f.id.trim()}\" already exists.")
                                } else null,
                            ) { f = f.copy(id = it) }
                        }
                        LabeledField(
                            label = tr("显示名（可选）", "Display Name (optional)"),
                            value = f.name,
                            placeholder = presetHint?.name ?: tr("列表展示名称，留空使用 ID", "Name shown in list; defaults to ID"),
                            monospace = false,
                            clearable = true,
                        ) { f = f.copy(name = it) }
                        LabeledField(
                            label = "Base URL",
                            value = f.baseUrl,
                            placeholder = presetHint?.defaultBaseUrl ?: "https://api.example.com/v1",
                            keyboardType = KeyboardType.Uri,
                            clearable = true,
                            labelTrailing = {
                                FormActionChip(
                                    label = tr("粘贴", "Paste"),
                                    icon = Lucide.Copy,
                                    onClick = {
                                        val pasted = readClipboard()
                                        if (pasted.isNotEmpty()) f = f.copy(baseUrl = pasted)
                                    },
                                )
                            },
                        ) { f = f.copy(baseUrl = it) }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = tr("接口协议（api）", "API Protocol"),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                color = p.inkSecondary,
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                COMMON_APIS.forEach { choice ->
                                    CodexChip(
                                        text = choice.label,
                                        selected = f.api == choice.api,
                                        onClick = { f = f.copy(api = choice.api) },
                                    )
                                }
                            }
                        }
                        LabeledField(
                            label = tr("协议标识（可自填）", "Protocol Identifier"),
                            value = f.api,
                            placeholder = presetHint?.defaultApi ?: "openai-completions",
                            keyboardType = KeyboardType.Ascii,
                            clearable = true,
                        ) { f = f.copy(api = it) }
                    }
                }

                // 2. Credentials & Headers
                ModelsSectionLabel(tr("凭据与请求头", "Credentials & Headers"))
                ModelsCard {
                    Column {
                        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            LabeledField(
                                label = tr("API Key", "API Key"),
                                value = f.apiKey,
                                placeholder = tr("粘贴密钥（本地无密钥服务可留空）", "Paste API key (blank for keyless local servers)"),
                                secret = true,
                                labelTrailing = {
                                    FormActionChip(
                                        label = tr("粘贴", "Paste"),
                                        icon = Lucide.Copy,
                                        onClick = {
                                            val pasted = readClipboard()
                                            if (pasted.isNotEmpty()) f = f.copy(apiKey = pasted)
                                        },
                                    )
                                },
                            ) { f = f.copy(apiKey = it) }
                            LabeledField(
                                label = tr("额外请求头（每行 名称: 值）", "Extra Headers (Name: Value per line)"),
                                value = f.headersText,
                                placeholder = "X-Org: my-org",
                                singleLine = false,
                                error = if (headersInvalid) {
                                    tr("每行格式须为「名称: 值」（含英文冒号）", "Use one \"Name: Value\" per line")
                                } else null,
                            ) { f = f.copy(headersText = it) }
                        }
                        ModelsDivider()
                        ModelsToggleRow(
                            title = tr("用 Authorization Bearer 头发密钥", "Send Key via Authorization Bearer"),
                            supporting = tr(
                                "Anthropic / Gemini 原生接口建议关闭（默认走 x-api-key / x-goog-api-key）；OpenAI 兼容接口保持开启",
                                "Off uses x-api-key / x-goog-api-key on Anthropic/Gemini; On sends Authorization: Bearer",
                            ),
                            checked = f.authHeader,
                            onCheckedChange = { f = f.copy(authHeader = it) },
                        )
                    }
                }

                // 3. Compatibility (compat, collapsible)
                ModelsCard(accent = providerCompatOpen) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { providerCompatOpen = !providerCompatOpen }
                                .padding(horizontal = ModelsCardPadding, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = tr("兼容参数（compat）", "Compatibility (compat)"),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                    )
                                    if (f.compat.hasUiFields || f.compat.extra.isNotEmpty()) {
                                        TagPill(tr("已配置", "Configured"), tone = p.accent)
                                    }
                                }
                                Text(
                                    text = tr("思考格式 · max_tokens 字段 · developer 角色 · reasoning_effort 开关", "Thinking format · max_tokens field · developer role · reasoning_effort toggle"),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                    color = p.inkMuted,
                                )
                            }
                            Text(
                                text = if (providerCompatOpen) tr("收起", "Hide") else tr("展开", "Show"),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (providerCompatOpen) p.accent else p.inkMuted,
                            )
                        }
                        if (providerCompatOpen) {
                            ModelsDivider()
                            CompatEditorFields(
                                compat = f.compat,
                                onChange = { f = f.copy(compat = it) },
                                modifier = Modifier.padding(ModelsCardPadding),
                            )
                        }
                    }
                }

                // 4. Models list + Fetch / Add toolbar
                ModelsSectionLabel(
                    text = tr("模型（${f.models.size}）", "Models (${f.models.size})"),
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FormActionChip(
                                label = if (probing) tr("拉取中…", "Fetching…") else tr("拉取模型", "Fetch"),
                                icon = Lucide.RefreshCw,
                                accent = true,
                                loading = probing,
                                enabled = !probing,
                                onClick = {
                                    probeError = null
                                    probeNotice = null
                                    val url = f.baseUrl.trim()
                                    if (url.isEmpty()) {
                                        probeError = tr("请先在上方填写 Base URL，再点「拉取模型」。", "Enter a Base URL above before fetching models.")
                                        return@FormActionChip
                                    }
                                    if (headersInvalid) {
                                        probeError = tr("自定义请求头格式有误，请修正后再拉取。", "Fix custom headers format before fetching.")
                                        return@FormActionChip
                                    }
                                    probing = true
                                    scope.launch {
                                        ChannelBEndpointProber.probe(
                                            providerId = activeId,
                                            baseUrl = url,
                                            api = f.api,
                                            apiKey = f.apiKey,
                                            authHeader = f.authHeader,
                                            headersText = f.headersText,
                                        ).onSuccess { result ->
                                            probing = false
                                            if (result.models.isEmpty()) {
                                                probeNotice = tr("接口未返回可用模型，可点「添加」手动录入。", "Endpoint returned 0 models. Tap Add to enter manually.")
                                            } else {
                                                if (f.models.isNotEmpty()) {
                                                    val refMap = result.models.associate { it.id.trim().lowercase() to it.toModelForm() }
                                                    val synced = ChannelBProviderForm.enrichExistingModels(f.models, refMap)
                                                    if (synced.enrichedModelCount > 0) {
                                                        f = f.copy(models = synced.models)
                                                        probeNotice = tr(
                                                            "已自动补齐 ${synced.enrichedModelCount} 个已有模型的最新能力。",
                                                            "Auto-enriched capabilities for ${synced.enrichedModelCount} existing model(s).",
                                                        )
                                                    }
                                                }
                                                probeResult = result.endpoint to result.models
                                            }
                                        }.onFailure { err ->
                                            probing = false
                                            probeError = err.message ?: tr("拉取失败，可手动添加模型。", "Fetch failed; you can still add models manually.")
                                        }
                                    }
                                },
                            )
                            FormActionChip(
                                label = tr("添加", "Add"),
                                icon = Lucide.Plus,
                                onClick = {
                                    probeNotice = null
                                    editingModel = ModelEditTarget.New
                                },
                            )
                        }
                    },
                )

                probeError?.let { msg ->
                    FormBanner(
                        text = msg,
                        tone = p.danger,
                        icon = Lucide.X,
                        onDismiss = { probeError = null },
                        modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                    )
                }
                probeNotice?.let { msg ->
                    FormBanner(
                        text = msg,
                        tone = p.success,
                        icon = Lucide.Check,
                        onDismiss = { probeNotice = null },
                        modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                    )
                }

                if (f.models.isEmpty()) {
                    ModelsCard {
                        Text(
                            text = tr(
                                "尚未添加模型。填写 Base URL 后点右上角「拉取模型」自动探测并静默补全能力，或点「添加」手动录入。",
                                "No models yet. Fill Base URL then tap Fetch to auto-discover & enrich capabilities, or tap Add manually.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            modifier = Modifier.padding(ModelsCardPadding),
                        )
                    }
                } else {
                    if (f.models.size >= 5) {
                        Box(Modifier.padding(horizontal = ModelsPageHorizontal)) {
                            CodexSearchField(
                                value = modelSearch,
                                onValueChange = { modelSearch = it },
                                placeholder = tr("筛选已配置模型 (${f.models.size})", "Filter configured models (${f.models.size})"),
                            )
                        }
                    }
                    val visible = remember(f.models, modelSearch) {
                        val q = modelSearch.trim().lowercase()
                        f.models.mapIndexedNotNull { idx, m ->
                            if (q.isEmpty() || m.id.lowercase().contains(q) || m.name.lowercase().contains(q)) idx to m else null
                        }
                    }
                    ModelsCard {
                        if (visible.isEmpty()) {
                            Text(
                                text = tr("没有匹配「$modelSearch」的模型", "No models matching \"$modelSearch\""),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                                modifier = Modifier.padding(ModelsCardPadding),
                            )
                        } else {
                            Column {
                                visible.forEachIndexed { pos, (realIdx, model) ->
                                    if (pos > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                    ConfiguredModelRow(
                                        model = model,
                                        index = realIdx,
                                        onClick = { editingModel = ModelEditTarget.Existing(realIdx) },
                                    )
                                }
                            }
                        }
                    }
                }

                error?.let { msg ->
                    FormBanner(
                        text = msg,
                        tone = p.danger,
                        icon = Lucide.X,
                        onDismiss = { error = null },
                        modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                    )
                }
            }

            // Sticky bottom bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = p.surface,
                border = BorderStroke(0.5.dp, p.border),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ModelsPageHorizontal, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isNew && onDelete != null) {
                        DestructiveAction(text = tr("删除", "Delete"), onClick = { confirmDelete = true })
                    }
                    SecondaryAction(text = tr("取消", "Cancel"), onClick = onDismiss)
                    PrimaryAction(
                        text = tr("保存配置", "Save"),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val cleanId = (if (isNew) f.id else initial.id).trim()
                            if (cleanId.isEmpty()) {
                                error = tr("供应商 ID 不能为空。", "Provider ID cannot be empty.")
                                return@PrimaryAction
                            }
                            if (isNew && idCheck == IdCheck.AlreadyCustom) {
                                error = tr("已存在「$cleanId」，请直接编辑它。", "Provider \"$cleanId\" already exists.")
                                return@PrimaryAction
                            }
                            val toSave = f.copy(id = cleanId)
                            when (val res = toSave.toJson()) {
                                is ChannelBProviderForm.SaveResult.Invalid -> error = res.message
                                is ChannelBProviderForm.SaveResult.Ok -> {
                                    error = null
                                    onSave(toSave, if (isNew) null else initial.id)
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    // Dedicated single-model detail editor
    editingModel?.let { target ->
        val existingIdx = (target as? ModelEditTarget.Existing)?.index
        val initialModel = existingIdx?.let { f.models.getOrNull(it) } ?: ChannelBProviderForm.ModelForm()
        val otherIds = remember(f.models, existingIdx) {
            f.models.mapIndexedNotNull { i, m -> if (i == existingIdx) null else m.id.trim().takeIf(String::isNotEmpty) }.toSet()
        }
        CodexModelDetailEditorSheet(
            initial = initialModel,
            isNew = target is ModelEditTarget.New,
            providerApi = f.api,
            providerId = activeId,
            otherModelIds = otherIds,
            onDismiss = { editingModel = null },
            onDelete = existingIdx?.let { idx ->
                {
                    f = f.copy(models = f.models.filterIndexed { j, _ -> j != idx })
                    editingModel = null
                }
            },
            onSave = { saved ->
                f = when (target) {
                    is ModelEditTarget.New -> f.copy(models = f.models.filterNot { it.isBlankPlaceholder } + saved)
                    is ModelEditTarget.Existing -> f.copy(
                        models = f.models.mapIndexed { j, m -> if (j == target.index) saved else m },
                    )
                }
                editingModel = null
            },
        )
    }

    // Multi-select probed model importer
    probeResult?.let { (endpoint, probedList) ->
        val existingIds = remember(f.models) { f.models.mapNotNull { it.id.trim().takeIf(String::isNotEmpty) }.toSet() }
        CodexProbeModelsSheet(
            endpoint = endpoint,
            models = probedList,
            existingIds = existingIds,
            onDismiss = { probeResult = null },
            onConfirm = { picked ->
                val incoming = picked.map { it.toModelForm() }
                val beforeIds = f.models.mapNotNull { it.id.trim().takeIf(String::isNotEmpty) }.toSet()
                val merged = ChannelBProviderForm.mergeProbedModels(f.models, incoming)
                val added = merged.count { it.id.trim().isNotEmpty() && it.id.trim() !in beforeIds }
                f = f.copy(models = merged)
                probeResult = null
                if (added > 0) {
                    probeError = null
                    probeNotice = tr(
                        "已导入 $added 个模型，轻点任意模型可微调参数，最后点「保存配置」生效。",
                        "Imported $added model(s). Tap any model to fine-tune, then tap Save.",
                    )
                }
            },
        )
    }

    if (confirmDelete && !isNew && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = p.surfaceElevated,
            titleContentColor = p.ink,
            textContentColor = p.inkSecondary,
            title = { Text(tr("删除供应商「${initial.name.ifBlank { initial.id }}」？", "Delete \"${initial.name.ifBlank { initial.id }}\"?")) },
            text = { Text(tr("将从扩展配置及 config.toml 中移除该供应商及其自定义模型。", "Removes this provider and its models from Channel B config and config.toml.")) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete(initial.id)
                    },
                ) { Text(tr("删除", "Delete"), color = p.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(tr("取消", "Cancel"), color = p.inkSecondary) }
            },
        )
    }
}
