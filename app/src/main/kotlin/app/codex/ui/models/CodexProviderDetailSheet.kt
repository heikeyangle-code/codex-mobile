package app.codex.ui.models

import android.content.ClipboardManager
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.X
import kotlinx.coroutines.launch

/**
 * Provider Connect & Detail Sheet (ported from `ProviderConnectSheet.kt` into `CodexTheme`).
 *
 * Opens when tapping ANY built-in extended preset or configured Channel B provider:
 *  - Branded monochrome avatar + connection status + provider ID + host badge
 *  - Quick API Key setup card (1-tap clipboard paste, password reveal, Save & Connect)
 *  - Full Config / Compat edit + live `/models` fetch + Delete with confirmation
 *  - Searchable model catalog for this provider with 1-tap activation
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexProviderDetailSheet(
    facts: ProviderFacts,
    activeCodexProviderId: String,
    activeModelId: String,
    codexIdFor: (String) -> String,
    onDismiss: () -> Unit,
    onSaveForm: (ChannelBProviderForm, String?) -> Unit,
    onDeleteProvider: (String) -> Unit,
    onActivateModel: (ChannelBProviderForm, String) -> Unit,
    onEditFullForm: (ChannelBProviderForm, Boolean) -> Unit,
) {
    val p = LocalCodexPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val starterForm = remember(facts.id, facts.form) {
        facts.form ?: facts.preset?.toStarterForm() ?: ChannelBProviderForm(id = facts.id, name = facts.name)
    }

    var apiKey by remember(facts.id, starterForm.apiKey) { mutableStateOf(starterForm.apiKey) }
    var baseUrl by remember(facts.id, starterForm.baseUrl) { mutableStateOf(starterForm.baseUrl) }
    var modelQuery by remember(facts.id) { mutableStateOf("") }
    var note by remember(facts.id) { mutableStateOf<String?>(null) }
    var noteIsError by remember(facts.id) { mutableStateOf(false) }
    var probing by remember(facts.id) { mutableStateOf(false) }
    var probedBatch by remember(facts.id) { mutableStateOf<Pair<String, List<ChannelBCatalog.ProbedModel>>?>(null) }
    var confirmDelete by remember(facts.id) { mutableStateOf(false) }

    val codexProvId = remember(facts.id) { codexIdFor(facts.id) }
    val models = remember(starterForm, modelQuery) {
        starterForm.models
            .map { it.toModelFacts(starterForm) }
            .filter { matches(modelQuery, it.title, it.id) }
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
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f),
            contentPadding = PaddingValues(top = 2.dp, bottom = 24.dp),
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
                            if (starterForm.models.isNotEmpty()) {
                                Text(
                                    text = tr("${starterForm.models.size} 模型", "${starterForm.models.size} models"),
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
                            .clickable(onClick = onDismiss),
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

            // 2. Quick Connect (API Key + Base URL) Card
            item(key = "quick_connect") {
                ModelsCard(accent = !facts.configured) {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Lucide.KeyRound, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = if (facts.configured) tr("凭据与端点", "Credentials & Endpoint")
                                else tr("快速接入 ${facts.title}", "Quick Connect ${facts.title}"),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = p.ink,
                            )
                        }
                        LabeledField(
                            label = "Base URL",
                            value = baseUrl,
                            placeholder = facts.preset?.defaultBaseUrl ?: "https://api.example.com/v1",
                            clearable = true,
                        ) { baseUrl = it }
                        LabeledField(
                            label = if (facts.preset?.requiresApiKey == false) {
                                tr("API Key（本地服务可留空）", "API Key (optional for local server)")
                            } else {
                                "API Key"
                            },
                            value = apiKey,
                            placeholder = tr("粘贴 API Key", "Paste API Key"),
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
                            text = if (facts.configured) tr("保存更新", "Save Changes") else tr("保存并连接", "Save & Connect"),
                            fullWidth = true,
                            onClick = {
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
                                        onSaveForm(nextForm, if (facts.configured) facts.id else null)
                                        noteIsError = false
                                        note = tr("已保存并同步至 ~/.codex/config.toml。", "Saved and synced to ~/.codex/config.toml.")
                                    }
                                }
                            },
                        )
                    }
                }
            }

            // 3. Actions row (Fetch /models, Edit Full Config, Delete)
            item(key = "actions") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ModelsPageHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FormActionChip(
                        label = if (probing) tr("探测中…", "Probing…") else tr("拉取 /models", "Fetch /models"),
                        icon = Lucide.RefreshCw,
                        accent = true,
                        loading = probing,
                        onClick = {
                            val url = baseUrl.trim()
                            if (url.isEmpty()) {
                                noteIsError = true
                                note = tr("请先填写 Base URL。", "Enter a Base URL first.")
                                return@FormActionChip
                            }
                            probing = true
                            note = null
                            scope.launch {
                                ChannelBEndpointProber.probe(
                                    providerId = facts.id,
                                    baseUrl = url,
                                    api = starterForm.api,
                                    apiKey = apiKey.trim(),
                                    authHeader = starterForm.authHeader,
                                    headersText = starterForm.headersText,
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
                        label = tr("高级配置 / compat", "Full Config"),
                        icon = Lucide.Pencil,
                        onClick = {
                            onEditFullForm(
                                starterForm.copy(baseUrl = baseUrl.trim(), apiKey = apiKey.trim()),
                                !facts.configured,
                            )
                        },
                    )
                    if (facts.configured) {
                        FormActionChip(
                            label = tr("删除", "Delete"),
                            onClick = { confirmDelete = true },
                        )
                    }
                }
            }

            // 4. Models list for this provider
            item(key = "models_header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModelsSectionLabel(
                        text = tr("可用模型（${starterForm.models.size}）", "Available Models (${starterForm.models.size})"),
                        subtitle = if (!facts.configured) {
                            tr("点任意模型将自动保存此供应商并立即切换激活", "Tap any model to save this provider and activate immediately")
                        } else null,
                    )
                    if (starterForm.models.size >= 5) {
                        CodexSearchField(
                            value = modelQuery,
                            onValueChange = { modelQuery = it },
                            placeholder = tr("搜索模型…", "Search models…"),
                            modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                        )
                    }
                }
            }

            if (models.isEmpty()) {
                item(key = "models_empty") {
                    ModelsCard {
                        Text(
                            text = tr("暂无模型。点击上方「拉取 /models」一键导入，或进入「高级配置」手动添加。", "No models yet. Tap Fetch /models above or open Full Config to add one."),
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
                            models.forEachIndexed { idx, m ->
                                if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                val isCurrent = activeModelId == m.id &&
                                    (activeCodexProviderId.equals(codexProvId, ignoreCase = true) ||
                                        activeCodexProviderId.equals(facts.id, ignoreCase = true))
                                ModelRow(
                                    model = m,
                                    current = isCurrent,
                                    selected = isCurrent,
                                    onClick = {
                                        val effectiveForm = starterForm.copy(
                                            baseUrl = baseUrl.trim(),
                                            apiKey = apiKey.trim(),
                                        )
                                        if (!facts.configured || apiKey.trim() != starterForm.apiKey || baseUrl.trim() != starterForm.baseUrl) {
                                            onSaveForm(effectiveForm, if (facts.configured) facts.id else null)
                                        }
                                        onActivateModel(effectiveForm, m.id)
                                        onDismiss()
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
                    baseUrl = baseUrl.trim(),
                    apiKey = apiKey.trim(),
                    models = merged,
                )
                onSaveForm(updatedForm, if (facts.configured) facts.id else null)
                probedBatch = null
                noteIsError = false
                note = tr("已导入 ${picked.size} 个模型并保存。", "Imported ${picked.size} model(s) and saved.")
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = p.surfaceElevated,
            titleContentColor = p.ink,
            textContentColor = p.inkSecondary,
            title = { Text(tr("删除供应商「${facts.title}」？", "Delete \"${facts.title}\"?")) },
            text = { Text(tr("将移除此供应商凭据及 config.toml 中的对应条目。", "Removes this provider's credentials and config.toml entry.")) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDeleteProvider(facts.id)
                        onDismiss()
                    },
                ) { Text(tr("删除", "Delete"), color = p.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(tr("取消", "Cancel"), color = p.inkSecondary) }
            },
        )
    }
}
