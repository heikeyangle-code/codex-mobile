package app.codex.ui.models

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X

/**
 * Advanced Pi-AI Model Behavior Sheets (1:1 port of `pi-android` `ModelsSheets.kt` in `CodexTheme`):
 *  1. [CodexScopedModelsSheet]: multi-select & reorder models across Channel A + connected Channel B
 *     providers for quick cycling & pinned console access (`prefs.json` `scopedModels`).
 *  2. [CodexModelThinkingLevelsSheet]: two-step picker to configure per-model default reasoning effort
 *     honoring each model's `supportedThinkingLevels` (`prefs.json` `modelThinkingLevels`).
 */

@Composable
private fun SmallSheetIconBtn(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(8.dp)
    val bg = when {
        !enabled -> p.surfaceWell.copy(alpha = 0.5f)
        destructive -> p.dangerSoft
        else -> p.surfaceWell
    }
    val border = when {
        !enabled -> p.border.copy(alpha = 0.5f)
        destructive -> p.danger.copy(alpha = 0.45f)
        else -> p.border
    }
    val tint = when {
        !enabled -> p.inkMuted.copy(alpha = 0.4f)
        destructive -> p.danger
        else -> p.inkSecondary
    }
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(shape)
            .background(bg)
            .border(0.5.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(14.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexScopedModelsSheet(
    models: List<ModelFacts>,
    initialScoped: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val p = LocalCodexPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var selectedKeys by remember(initialScoped) { mutableStateOf(initialScoped.distinct()) }

    val modelByKey = remember(models) { models.associateBy { it.compositeKey } }
    val selectedSet = remember(selectedKeys) { selectedKeys.toSet() }
    val groups = remember(models, query) {
        val filtered = models.filter { matches(query, it.title, it.id, it.providerName, it.providerId) }
        groupModels(filtered, activeProviderId = null)
    }

    fun toggleKey(key: String) {
        selectedKeys = if (key in selectedSet) selectedKeys.filterNot { it == key } else selectedKeys + key
    }

    fun moveSelected(index: Int, delta: Int) {
        val target = index + delta
        if (target !in selectedKeys.indices) return
        val mutable = selectedKeys.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(target, item)
        selectedKeys = mutable
    }

    fun toggleProvider(keys: List<String>) {
        val allIn = keys.isNotEmpty() && keys.all { it in selectedSet }
        selectedKeys = if (allIn) {
            selectedKeys.filterNot { it in keys }
        } else {
            (selectedKeys + keys).distinct()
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ModelsPageHorizontal),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tr("作用域与常用循环模型", "Scoped & Cycling Models"),
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                        color = p.ink,
                    )
                    Text(
                        text = if (selectedKeys.isEmpty()) {
                            tr("未选中任何模型 = 循环全部可用模型", "None selected = cycle through all available models")
                        } else {
                            tr("已选 ${selectedKeys.size} 个模型（将在对话控制台置顶显示）", "${selectedKeys.size} selected (pinned in chat model console)")
                        },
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

            CodexSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = tr("搜索模型或供应商", "Search models or providers"),
                modifier = Modifier.padding(horizontal = ModelsPageHorizontal, vertical = 10.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ModelsPageHorizontal, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CodexChip(
                    text = tr("全选可见", "Select Visible"),
                    onClick = {
                        val visible = groups.flatMap { g -> g.models.map { it.compositeKey } }
                        selectedKeys = (selectedKeys + visible).distinct()
                    },
                )
                CodexChip(
                    text = tr("清空", "Clear"),
                    enabled = selectedKeys.isNotEmpty(),
                    onClick = { selectedKeys = emptyList() },
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(top = 8.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (selectedKeys.isNotEmpty() && query.isBlank()) {
                    item(key = "sel_hdr") {
                        ModelsSectionLabel(tr("已选顺序（${selectedKeys.size}）", "Selected Order (${selectedKeys.size})"))
                    }
                    item(key = "sel_card") {
                        ModelsCard {
                            Column {
                                selectedKeys.forEachIndexed { idx, key ->
                                    if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                    val info = modelByKey[key]
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = ModelsCardPadding, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "${idx + 1}. ${info?.title ?: key.substringAfter('/')}",
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                color = p.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = key,
                                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                                color = p.inkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        SmallSheetIconBtn(
                                            icon = Lucide.ChevronUp,
                                            contentDescription = tr("上移", "Move up"),
                                            enabled = idx > 0,
                                            onClick = { moveSelected(idx, -1) },
                                        )
                                        SmallSheetIconBtn(
                                            icon = Lucide.ChevronDown,
                                            contentDescription = tr("下移", "Move down"),
                                            enabled = idx < selectedKeys.lastIndex,
                                            onClick = { moveSelected(idx, 1) },
                                        )
                                        SmallSheetIconBtn(
                                            icon = Lucide.X,
                                            contentDescription = tr("移除", "Remove"),
                                            destructive = true,
                                            onClick = { toggleKey(key) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                groups.forEach { g ->
                    val provKeys = g.models.map { it.compositeKey }
                    val allIn = provKeys.isNotEmpty() && provKeys.all { it in selectedSet }
                    item(key = "grp_hdr:${g.providerId}") {
                        ModelsSectionLabel(
                            text = "${g.providerName} · ${g.models.size}",
                            modifier = Modifier.padding(top = 4.dp),
                            trailing = {
                                CodexChip(
                                    text = if (allIn) tr("取消全选", "Deselect All") else tr("全选该供应商", "Select Provider"),
                                    selected = allIn,
                                    onClick = { toggleProvider(provKeys) },
                                )
                            },
                        )
                    }
                    item(key = "grp_card:${g.providerId}") {
                        ModelsCard {
                            Column {
                                g.models.forEachIndexed { idx, m ->
                                    if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                    val key = m.compositeKey
                                    ModelRow(
                                        model = m,
                                        current = false,
                                        selected = key in selectedSet,
                                        onClick = { toggleKey(key) },
                                    )
                                }
                            }
                        }
                    }
                }

                if (groups.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            text = tr("没有可用或匹配的模型，请先连接至少一个供应商。", "No available or matching models. Connect a provider first."),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            modifier = Modifier.padding(horizontal = ModelsPageHorizontal + 4.dp, vertical = 14.dp),
                        )
                    }
                }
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
                        text = tr("保存循环列表", "Save Scoped Models"),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onSave(selectedKeys)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}

private fun thinkingLevelDescription(level: String): Pair<String, String> = when (level.lowercase()) {
    "off", "none" -> tr("关闭", "Off") to tr("关闭思考，直接快速输出", "Disable reasoning and respond directly")
    "minimal" -> tr("极简", "Minimal") to tr("最少推理（约 1k token 预算）", "Minimal reasoning (~1k token budget)")
    "low" -> tr("轻度", "Low") to tr("轻量推理（约 2k token 预算）", "Light reasoning (~2k token budget)")
    "medium" -> tr("均衡", "Medium") to tr("均衡推理（约 8k token 预算）", "Balanced reasoning (~8k token budget)")
    "high" -> tr("深度", "High") to tr("深度推理（约 16k token 预算）", "Deep reasoning (~16k token budget)")
    "xhigh" -> tr("超深", "Extra High") to tr("极深推理（约 32k token 预算）", "Very deep reasoning (~32k token budget)")
    "max" -> tr("极限", "Max") to tr("最大推理深度", "Maximum reasoning depth")
    else -> level to ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexModelThinkingLevelsSheet(
    models: List<ModelFacts>,
    overrides: Map<String, String>,
    defaultLevel: String,
    onDismiss: () -> Unit,
    onSetLevel: (modelKey: String, level: String?) -> Unit,
) {
    val p = LocalCodexPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var selectedModel by remember { mutableStateOf<ModelFacts?>(null) }

    val reasoningModels = remember(models, overrides, query) {
        val pool = models.filter {
            it.reasoning || it.supportedThinkingLevels.isNotEmpty() || it.compositeKey in overrides
        }
        pool.filter { matches(query, it.title, it.id, it.providerName, it.providerId) }
            .sortedWith(
                compareByDescending<ModelFacts> { it.compositeKey in overrides }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.providerName }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
            )
    }

    val modelKeySet = remember(models) { models.map { it.compositeKey }.toSet() }
    val orphanOverrides = remember(overrides, modelKeySet) {
        overrides.filterKeys { it !in modelKeySet }.entries.toList()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = p.bg,
        contentColor = p.ink,
        shape = codexSquircle(CodexRadii.Sheet),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.88f)) {
            val active = selectedModel
            if (active == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ModelsPageHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = tr("逐模型思考等级", "Per-Model Thinking Level"),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                            color = p.ink,
                        )
                        Text(
                            text = tr(
                                "全局默认：${thinkingLevelLabel(defaultLevel)} · 已单独覆盖 ${overrides.size} 个模型",
                                "Global default: ${thinkingLevelLabel(defaultLevel)} · ${overrides.size} overridden",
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

                CodexSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = tr("搜索支持推理的模型", "Search reasoning models"),
                    modifier = Modifier.padding(horizontal = ModelsPageHorizontal, vertical = 10.dp),
                )

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (orphanOverrides.isNotEmpty() && query.isBlank()) {
                        item(key = "orphan_hdr") {
                            ModelsSectionLabel(tr("其他已配置覆盖", "Other Configured Overrides"))
                        }
                        item(key = "orphan_card") {
                            ModelsCard {
                                Column {
                                    orphanOverrides.forEachIndexed { idx, (key, lvl) ->
                                        if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = ModelsCardPadding, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(key, style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp), color = p.ink)
                                                Text(
                                                    tr("覆盖：${thinkingLevelLabel(lvl)}", "Override: ${thinkingLevelLabel(lvl)}"),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = p.accent,
                                                )
                                            }
                                            SmallSheetIconBtn(
                                                icon = Lucide.X,
                                                contentDescription = tr("移除", "Remove"),
                                                destructive = true,
                                                onClick = { onSetLevel(key, null) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (reasoningModels.isNotEmpty()) {
                        item(key = "rm_hdr") {
                            ModelsSectionLabel(tr("支持推理的模型（${reasoningModels.size}）", "Reasoning Models (${reasoningModels.size})"))
                        }
                        item(key = "rm_card") {
                            ModelsCard {
                                Column {
                                    reasoningModels.forEachIndexed { idx, m ->
                                        if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                        val currentLvl = overrides[m.compositeKey]
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { selectedModel = m }
                                                .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = m.title,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                    color = p.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = buildString {
                                                        append(m.providerName)
                                                        if (m.supportedThinkingLevels.isNotEmpty()) {
                                                            append(" · ")
                                                            append(m.supportedThinkingLevels.joinToString("/") { thinkingLevelLabel(it) })
                                                        }
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = p.inkMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (currentLvl != null) {
                                                TagPill(thinkingLevelLabel(currentLvl), tone = p.accent)
                                            } else {
                                                Text(
                                                    text = tr("跟随默认", "Default"),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = p.inkMuted,
                                                )
                                            }
                                            Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "empty") {
                            Text(
                                text = tr("没有找到支持推理的模型。", "No reasoning models found."),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                                modifier = Modifier.padding(horizontal = ModelsPageHorizontal + 4.dp, vertical = 14.dp),
                            )
                        }
                    }
                }
            } else {
                val key = active.compositeKey
                val currentLvl = overrides[key]
                val levels = active.supportedThinkingLevels.ifEmpty {
                    listOf("off", "minimal", "low", "medium", "high", "xhigh")
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ModelsPageHorizontal, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SmallSheetIconBtn(
                        icon = Lucide.ArrowLeft,
                        contentDescription = tr("返回", "Back"),
                        onClick = { selectedModel = null },
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = active.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = tr("$key · 切换该模型时自动应用", "$key · Auto-applied when selected"),
                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).padding(top = 8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "lvl_default") {
                        val isSel = currentLvl == null
                        ModelsCard(
                            accent = isSel,
                            onClick = {
                                onSetLevel(key, null)
                                selectedModel = null
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(ModelsCardPadding),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = tr("跟随全局默认（${thinkingLevelLabel(defaultLevel)}）", "Follow Global Default (${thinkingLevelLabel(defaultLevel)})"),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                    )
                                    Text(
                                        text = tr("移除此模型的单独覆盖设置", "Remove per-model override"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                    )
                                }
                                if (isSel) {
                                    Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    }

                    itemsIndexed(levels, key = { _, lvl -> "lvl:$lvl" }) { _, lvl ->
                        val isSel = currentLvl.equals(lvl, ignoreCase = true)
                        val (title, desc) = thinkingLevelDescription(lvl)
                        ModelsCard(
                            accent = isSel,
                            onClick = {
                                onSetLevel(key, lvl)
                                selectedModel = null
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(ModelsCardPadding),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                    )
                                    if (desc.isNotBlank()) {
                                        Text(
                                            text = desc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkMuted,
                                        )
                                    }
                                }
                                if (isSel) {
                                    Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
