package app.codex.ui.models

import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.models.ChannelBProviderForm
import app.codex.models.ChannelBRepository
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

private val prettyJson = Json { prettyPrint = true; prettyPrintIndent = "  " }

private data class ParsedProvidersJson(
    val providers: Map<String, JsonObject>?,
    val hasComments: Boolean,
    val modelCount: Int,
    val error: String?,
)

/**
 * Bulk JSON / JSONC Import & Edit Sheet for Channel B (`models.json` compatible format).
 * Supports OpenDocument file picker, clipboard paste, pretty-format, Merge vs Replace,
 * live provider/model preview, and automatic 4-tier catalog capability enrichment on save.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CodexModelsJsonSheet(
    onDismiss: () -> Unit,
    onImported: (String) -> Unit,
) {
    val p = LocalCodexPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var existingMap by remember { mutableStateOf<Map<String, JsonObject>>(emptyMap()) }
    var text by remember { mutableStateOf("") }
    var mergeExisting by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val current = ChannelBRepository.exportRawProvidersMap(context)
        existingMap = current
        if (current.isNotEmpty()) {
            val root = JsonObject(mapOf("providers" to JsonObject(current)))
            text = runCatching { prettyJson.encodeToString(JsonObject.serializer(), root) }.getOrDefault("")
            mergeExisting = false
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (content.isNullOrBlank()) {
                error = tr("所选文件为空", "Selected file is empty")
            } else {
                error = null
                text = content
                if (existingMap.isNotEmpty()) mergeExisting = true
            }
        }.onFailure { err ->
            error = err.message ?: tr("读取文件失败", "Failed to read file")
        }
    }

    val parsed = remember(text) {
        val raw = text.trim()
        if (raw.isEmpty()) {
            ParsedProvidersJson(null, false, 0, null)
        } else {
            val stripped = ChannelBProviderForm.stripJsonComments(raw)
            val hasComments = stripped != raw
            runCatching {
                val root = Json.parseToJsonElement(stripped) as? JsonObject
                    ?: return@runCatching ParsedProvidersJson(null, hasComments, 0, tr("根元素必须是 JSON 对象", "Root must be a JSON object"))
                val provsObj = root["providers"] as? JsonObject
                    ?: return@runCatching ParsedProvidersJson(
                        null,
                        hasComments,
                        0,
                        tr("缺少 \"providers\" 对象（标准格式：{ \"providers\": { ... } }）", "Missing \"providers\" object (format: { \"providers\": { ... } })"),
                    )
                val provMap = LinkedHashMap<String, JsonObject>()
                var modelCount = 0
                for ((k, v) in provsObj) {
                    val obj = v as? JsonObject ?: continue
                    provMap[k] = obj
                    val arr = obj["models"] as? JsonArray ?: continue
                    modelCount += arr.count { it is JsonObject }
                }
                ParsedProvidersJson(provMap, hasComments, modelCount, null)
            }.getOrElse {
                ParsedProvidersJson(null, hasComments, 0, tr("JSON 语法有误", "Invalid JSON syntax"))
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = p.bg,
        contentColor = p.ink,
        shape = codexSquircle(CodexRadii.Sheet),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.90f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = ModelsPageHorizontal, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = tr("导入 / 编辑 models.json", "Import / Edit models.json"),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                            color = p.ink,
                        )
                        Text(
                            text = tr(
                                "完全兼容标准 models.json（支持 JSONC 注释），导入时自动补齐缺失的模型能力并热同步至 config.toml。",
                                "Compatible with standard models.json (JSONC supported); auto-enriches capabilities & syncs to config.toml.",
                            ),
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

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FormActionChip(
                        label = tr("选文件", "Pick File"),
                        icon = Lucide.Folder,
                        onClick = { filePicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    )
                    FormActionChip(
                        label = tr("粘贴", "Paste"),
                        icon = Lucide.Copy,
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            val pasted = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (pasted.isNotBlank()) {
                                error = null
                                text = pasted
                            }
                        },
                    )
                    FormActionChip(
                        label = tr("格式化", "Format"),
                        icon = Lucide.FileCode2,
                        enabled = text.isNotBlank(),
                        onClick = {
                            runCatching {
                                val el = Json.parseToJsonElement(ChannelBProviderForm.stripJsonComments(text.trim()))
                                prettyJson.encodeToString(JsonElement.serializer(), el)
                            }.onSuccess {
                                error = null
                                text = it
                            }.onFailure {
                                error = tr("JSON 语法有误，无法格式化", "Invalid JSON syntax; cannot format")
                            }
                        },
                    )
                }

                if (existingMap.isNotEmpty()) {
                    CodexSegmentedTrack(
                        options = listOf(tr("合并到现有配置", "Merge with Existing"), tr("整份覆盖", "Replace All")),
                        selectedIndex = if (mergeExisting) 0 else 1,
                        onSelect = { mergeExisting = it == 0 },
                    )
                }

                CodexInsetField(
                    value = text,
                    onValueChange = {
                        error = null
                        text = it
                    },
                    placeholder = "{\n  \"providers\": {\n    \"deepseek\": {\n      \"baseUrl\": \"https://api.deepseek.com/v1\",\n      \"api\": \"openai-completions\",\n      \"apiKey\": \"sk-...\",\n      \"models\": [{ \"id\": \"deepseek-chat\" }]\n    }\n  }\n}",
                    singleLine = false,
                    minHeight = 200.dp,
                    monospace = true,
                )

                if (parsed.error != null) {
                    FormBanner(text = parsed.error, tone = p.danger, icon = Lucide.X)
                } else if (!parsed.providers.isNullOrEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = p.surface,
                        border = BorderStroke(0.5.dp, p.accent.copy(alpha = 0.45f)),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = tr(
                                        "检测到 ${parsed.providers.size} 个供应商 · ${parsed.modelCount} 个模型",
                                        "Detected ${parsed.providers.size} provider(s) · ${parsed.modelCount} model(s)",
                                    ),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = p.accent,
                                )
                                if (parsed.hasComments) TagPill("JSONC")
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                parsed.providers.keys.forEach { TagPill(it) }
                            }
                        }
                    }
                }

                error?.let { FormBanner(text = it, tone = p.danger, icon = Lucide.X) }
            }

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
                ) {
                    SecondaryAction(text = tr("取消", "Cancel"), onClick = onDismiss)
                    PrimaryAction(
                        text = if (saving) tr("导入中…", "Saving…") else tr("校验并保存", "Validate & Save"),
                        enabled = !saving && !parsed.providers.isNullOrEmpty() && parsed.error == null,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val incoming = parsed.providers ?: return@PrimaryAction
                            saving = true
                            error = null
                            scope.launch {
                                ChannelBRepository.importProvidersJson(context, incoming, mergeExisting)
                                    .onSuccess { list ->
                                        onImported(
                                            tr(
                                                "已保存扩展配置（共 ${list.size} 个供应商）。",
                                                "Saved extended config (${list.size} provider(s)).",
                                            ),
                                        )
                                        onDismiss()
                                    }
                                    .onFailure { err ->
                                        saving = false
                                        error = err.message ?: tr("保存失败", "Save failed")
                                    }
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * Unified Cross-Provider Model Picker Sheet covering BOTH Channel A (Native) and Channel B (Extended).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexUnifiedModelPickerSheet(
    models: List<ModelFacts>,
    activeProviderId: String,
    activeModelId: String,
    codexIdFor: (String) -> String,
    onDismiss: () -> Unit,
    onPick: (ModelFacts) -> Unit,
) {
    val p = LocalCodexPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }

    val filtered = remember(models, query) {
        models.filter { matches(query, it.title, it.id, it.providerName, it.providerId) }
    }
    val groups = remember(filtered, activeProviderId) {
        groupModels(filtered, activeProviderId)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = p.bg,
        contentColor = p.ink,
        shape = codexSquircle(CodexRadii.Sheet),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ModelsPageHorizontal),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr("切换模型（${models.size} 可用）", "Switch Model (${models.size} available)"),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                    color = p.ink,
                )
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
            CodexSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = tr("搜索模型或供应商", "Search models or providers"),
                modifier = Modifier.padding(horizontal = ModelsPageHorizontal, vertical = 10.dp),
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (groups.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            text = tr("没有匹配的模型。", "No matching models."),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            modifier = Modifier.padding(horizontal = ModelsPageHorizontal + 4.dp, vertical = 14.dp),
                        )
                    }
                }
                groups.forEach { group ->
                    item(key = "hdr:${group.providerId}") {
                        ModelsSectionLabel(
                            text = "${group.providerName} · ${group.models.size}",
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    item(key = "grp:${group.providerId}") {
                        ModelsCard {
                            Column {
                                group.models.forEachIndexed { idx, m ->
                                    if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                    val expectedProv = if (m.isNativeChannelA) m.providerId else codexIdFor(m.providerId)
                                    val isCurrent = activeModelId == m.id &&
                                        (activeProviderId.equals(expectedProv, ignoreCase = true) ||
                                            activeProviderId.equals(m.providerId, ignoreCase = true))
                                    ModelRow(
                                        model = m,
                                        current = isCurrent,
                                        selected = isCurrent,
                                        onClick = {
                                            onPick(m)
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
    }
}
