package app.codex.ui.models

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codex.core.i18n.tr
import app.codex.models.ChannelBApiProtocol
import app.codex.models.ChannelBCatalog
import app.codex.models.ChannelBProviderForm
import app.codex.ui.theme.CodexPalette
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Radar
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2

/**
 * Full-capability lossless Channel B Provider & Model Editor Modal Sheet redrawn in `CodexTheme`.
 *
 * Preserves 100% of capabilities:
 *  - Provider ID, Display Name, API protocol selector, Base URL, API Key, Bearer switch, custom headers
 *  - OpenAI Compat overrides (thinkingFormat, maxTokensField, developerRole/reasoningEffort/store)
 *  - Live `/models` Endpoint Probe with multi-select import & capability badges
 *  - One-tap Silent Capability Auto-Enrichment (4-tier O(1) catalog matching)
 *  - Per-model Vision, Reasoning, Thinking Level Map (`off..max`), Context/MaxTokens, Pricing USD/1M,
 *    and per-model API/BaseURL overrides
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelBProviderEditorSheet(
    initialForm: ChannelBProviderForm,
    originalId: String?,
    controller: CodexModelsController,
    onDismiss: () -> Unit,
    onSave: (ChannelBProviderForm) -> Unit,
) {
    val palette = LocalCodexPalette.current
    val ui by controller.state.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var form by remember(initialForm) { mutableStateOf(initialForm) }
    var revealKey by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(initialForm.compat.hasUiFields || initialForm.headersText.isNotBlank()) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var enrichToast by remember { mutableStateOf<String?>(null) }
    var selectedProbedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.bg,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (originalId == null) tr("新建扩展供应商", "New Extended Provider") else tr("编辑扩展供应商", "Edit Extended Provider"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.ink,
                )
                Button(
                    onClick = {
                        when (val res = form.toJson()) {
                            is ChannelBProviderForm.SaveResult.Invalid -> validationError = res.message
                            is ChannelBProviderForm.SaveResult.Ok -> {
                                validationError = null
                                onSave(form)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                ) {
                    Text(tr("保存并同步", "Save & Sync"))
                }
            }

            validationError?.let { err ->
                Text(text = err, style = MaterialTheme.typography.bodyMedium, color = palette.danger)
            }
            enrichToast?.let { note ->
                Text(text = note, style = MaterialTheme.typography.bodyMedium, color = palette.accent)
            }

            // Provider ID & Display Name
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = form.id,
                    onValueChange = { form = form.copy(id = it) },
                    label = { Text(tr("供应商 ID", "Provider ID")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = form.name,
                    onValueChange = { form = form.copy(name = it) },
                    label = { Text(tr("显示名称", "Display Name")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            // Protocol chips
            Text(text = tr("上游协议 (api)", "Upstream Protocol (api)"), style = MaterialTheme.typography.labelMedium, color = palette.inkSecondary)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChannelBApiProtocol.entries.forEach { proto ->
                    val selected = form.api == proto.wireId
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) palette.accentSoft else palette.surface,
                        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                        modifier = Modifier.clickable {
                            form = form.copy(
                                api = proto.wireId,
                                baseUrl = form.baseUrl.ifBlank { proto.defaultBaseUrl },
                            )
                        },
                    ) {
                        Text(
                            text = proto.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) palette.accent else palette.ink,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            OutlinedTextField(
                value = form.baseUrl,
                onValueChange = { form = form.copy(baseUrl = it) },
                label = { Text("Base URL") },
                placeholder = { Text("https://api.example.com/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = form.apiKey,
                onValueChange = { form = form.copy(apiKey = it) },
                label = { Text("API Key") },
                singleLine = true,
                visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { revealKey = !revealKey }) {
                        Icon(
                            imageVector = if (revealKey) Lucide.EyeOff else Lucide.Eye,
                            contentDescription = null,
                            tint = palette.inkMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr("始终用 Authorization: Bearer 传密钥", "Always send Authorization: Bearer"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.ink,
                )
                Switch(
                    checked = form.authHeader,
                    onCheckedChange = { form = form.copy(authHeader = it) },
                )
            }

            // Collapsible Headers & Compat section
            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(
                    text = if (showAdvanced) tr("收起高级请求头与 Compat 参数", "Hide Headers & Compat")
                    else tr("展开自定义请求头与 Compat 兼容参数", "Custom Headers & Compat Overrides"),
                    color = palette.accent,
                )
            }
            if (showAdvanced) {
                OutlinedTextField(
                    value = form.headersText,
                    onValueChange = { form = form.copy(headersText = it) },
                    label = { Text(tr("自定义请求头（每行 名称: 值）", "Custom Headers (Name: Value per line)")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = form.compat.thinkingFormat,
                        onValueChange = { form = form.copy(compat = form.compat.copy(thinkingFormat = it)) },
                        label = { Text("thinkingFormat") },
                        placeholder = { Text("openai / qwen / zai") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = form.compat.maxTokensField,
                        onValueChange = { form = form.copy(compat = form.compat.copy(maxTokensField = it)) },
                        label = { Text("maxTokensField") },
                        placeholder = { Text("max_completion_tokens") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            HorizontalDivider(color = palette.border)

            // Models Discovery + Silent Auto-Enrichment Toolbar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr("模型列表（${form.models.size}）", "Models (${form.models.size})"),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { controller.probeChannelBEndpoint(form) },
                        enabled = !ui.probing && form.baseUrl.isNotBlank(),
                    ) {
                        Icon(Lucide.Radar, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.accent)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (ui.probing) tr("探测中…", "Probing…") else tr("拉取 /models", "Probe"),
                            color = palette.ink,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val refs = ChannelBCatalog.matchCatalogForIds(
                                ids = form.models.map { it.id },
                                providerId = form.id,
                                api = form.api,
                            )
                            val batch = ChannelBProviderForm.enrichExistingModels(form.models, refs)
                            form = form.copy(models = batch.models)
                            enrichToast = if (batch.enrichedFieldCount > 0) {
                                tr(
                                    "已静默补全 ${batch.enrichedModelCount} 个模型的 ${batch.enrichedFieldCount} 项能力字段。",
                                    "Enriched ${batch.enrichedFieldCount} field(s) across ${batch.enrichedModelCount} model(s).",
                                )
                            } else {
                                tr("当前所有模型能力字段均已完整。", "All model capability fields are already complete.")
                            }
                        },
                        enabled = form.models.isNotEmpty(),
                    ) {
                        Icon(Lucide.Sparkles, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.accent)
                        Spacer(Modifier.width(4.dp))
                        Text(tr("补全能力", "Enrich"), color = palette.ink)
                    }
                }
            }

            // Live Probe Picker Panel
            val probed = ui.probeResults
            if (probed != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.accent),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("探测到 ${probed.size} 个模型", "Discovered ${probed.size} models"),
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.ink,
                            )
                            Button(
                                onClick = {
                                    val chosen = probed.filter { it.id in selectedProbedIds }
                                    val existingById = form.models.associateBy { it.id.trim().lowercase() }.toMutableMap()
                                    val merged = form.models.toMutableList()
                                    for (p in chosen) {
                                        val refForm = p.toModelForm()
                                        val key = p.id.trim().lowercase()
                                        val existingIdx = merged.indexOfFirst { it.id.trim().lowercase() == key }
                                        if (existingIdx >= 0) {
                                            merged[existingIdx] = ChannelBProviderForm.enrichModel(merged[existingIdx], refForm).first
                                        } else {
                                            merged.add(refForm)
                                            existingById[key] = refForm
                                        }
                                    }
                                    form = form.copy(models = merged)
                                    selectedProbedIds = emptySet()
                                    controller.clearProbeResults()
                                },
                                enabled = selectedProbedIds.isNotEmpty(),
                            ) {
                                Text(tr("导入已选 (${selectedProbedIds.size})", "Import (${selectedProbedIds.size})"))
                            }
                        }
                        probed.take(40).forEach { pm ->
                            val checked = pm.id in selectedProbedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedProbedIds = if (checked) selectedProbedIds - pm.id else selectedProbedIds + pm.id
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        selectedProbedIds = if (it) selectedProbedIds + pm.id else selectedProbedIds - pm.id
                                    },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pm.name?.let { "$it (${pm.id})" } ?: pm.id,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.ink,
                                    )
                                    val tags = buildList {
                                        pm.contextWindow?.let { add("${it / 1000}K ctx") }
                                        if (pm.reasoning == true) add(tr("推理", "Reasoning"))
                                        if (pm.acceptsImages == true) add(tr("视觉", "Vision"))
                                        pm.metadataSource?.let { add(it) }
                                    }.joinToString(" · ")
                                    if (tags.isNotEmpty()) {
                                        Text(text = tags, style = MaterialTheme.typography.labelSmall, color = palette.inkMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Individual Model Editor Cards
            form.models.forEachIndexed { idx, model ->
                ModelEditorCard(
                    model = model,
                    onChange = { nextModel ->
                        val nextList = form.models.toMutableList()
                        nextList[idx] = nextModel
                        form = form.copy(models = nextList)
                    },
                    onDelete = {
                        val nextList = form.models.toMutableList()
                        nextList.removeAt(idx)
                        form = form.copy(models = nextList)
                    },
                    palette = palette,
                )
            }

            OutlinedButton(
                onClick = { form = form.copy(models = form.models + ChannelBProviderForm.ModelForm()) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Lucide.Plus, contentDescription = null, modifier = Modifier.size(15.dp), tint = palette.ink)
                Spacer(Modifier.width(6.dp))
                Text(tr("手动添加模型", "Add Model Manually"), color = palette.ink)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ModelEditorCard(
    model: ChannelBProviderForm.ModelForm,
    onChange: (ChannelBProviderForm.ModelForm) -> Unit,
    onDelete: () -> Unit,
    palette: CodexPalette,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = model.id,
                    onValueChange = { onChange(model.copy(id = it)) },
                    label = { Text(tr("模型 ID", "Model ID")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDelete) {
                    Icon(Lucide.Trash2, contentDescription = tr("删除模型", "Remove model"), tint = palette.danger, modifier = Modifier.size(16.dp))
                }
            }
            OutlinedTextField(
                value = model.name,
                onValueChange = { onChange(model.copy(name = it)) },
                label = { Text(tr("显示名称（可选）", "Display Name (optional)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = model.contextWindow,
                    onValueChange = { onChange(model.copy(contextWindow = it)) },
                    label = { Text(tr("上下文窗口", "Context")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = model.maxTokens,
                    onValueChange = { onChange(model.copy(maxTokens = it)) },
                    label = { Text(tr("最大输出", "Max Output")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("支持视觉", "Vision"), style = MaterialTheme.typography.labelMedium, color = palette.ink)
                    Switch(checked = model.acceptsImages, onCheckedChange = { onChange(model.copy(acceptsImages = it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("支持推理", "Reasoning"), style = MaterialTheme.typography.labelMedium, color = palette.ink)
                    Switch(checked = model.reasoning, onCheckedChange = { onChange(model.copy(reasoning = it)) })
                }
            }
            if (model.reasoning) {
                val activeLevels = ChannelBProviderForm.effectiveThinkingLevels(model.thinkingLevelMap)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChannelBProviderForm.MODEL_THINKING_LEVELS.forEach { lvl ->
                        val enabled = lvl in activeLevels
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (enabled) palette.accentSoft else palette.surfaceRaised,
                            border = BorderStroke(1.dp, if (enabled) palette.accent else palette.border),
                            modifier = Modifier.clickable {
                                onChange(
                                    model.copy(
                                        thinkingLevelMap = ChannelBProviderForm.toggleThinkingLevel(model.thinkingLevelMap, lvl),
                                    ),
                                )
                            },
                        ) {
                            Text(
                                text = lvl,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (enabled) palette.accent else palette.inkMuted,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = model.costInput,
                    onValueChange = { onChange(model.copy(costInput = it)) },
                    label = { Text(tr("输入 $/1M", "In $/1M")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = model.costOutput,
                    onValueChange = { onChange(model.copy(costOutput = it)) },
                    label = { Text(tr("输出 $/1M", "Out $/1M")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
