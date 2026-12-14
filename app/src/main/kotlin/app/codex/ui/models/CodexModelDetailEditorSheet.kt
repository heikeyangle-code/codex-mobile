package app.codex.ui.models

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.models.ChannelBCatalog
import app.codex.models.ChannelBProviderForm
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.X
import kotlinx.coroutines.delay

private enum class ProbeFilter { All, OnlyNew, Vision, Reasoning }

/**
 * Shared `compat` editor block used at both Provider level and per-Model level.
 */
@Composable
internal fun CompatEditorFields(
    compat: ChannelBProviderForm.CompatForm,
    onChange: (ChannelBProviderForm.CompatForm) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = tr("思考参数格式（thinkingFormat）", "Thinking Format (thinkingFormat)"),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = p.inkSecondary,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                COMMON_THINKING_FORMATS.forEach { (value, label) ->
                    CodexChip(
                        text = label,
                        selected = compat.thinkingFormat == value,
                        onClick = { onChange(compat.copy(thinkingFormat = value)) },
                    )
                }
            }
            LabeledField(
                label = tr("自定义格式名（留空 = 自动探测）", "Custom Format (blank = auto-detect)"),
                value = compat.thinkingFormat,
                placeholder = "openai / deepseek / qwen / zai / together / chat-template",
                keyboardType = KeyboardType.Ascii,
                clearable = true,
            ) { onChange(compat.copy(thinkingFormat = it)) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = tr("最大输出字段（maxTokensField）", "Max Tokens Field (maxTokensField)"),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = p.inkSecondary,
            )
            val options = MAX_TOKENS_FIELD_OPTIONS
            val selectedIndex = options.indexOfFirst { it.first == compat.maxTokensField }.coerceAtLeast(0)
            CodexSegmentedTrack(
                options = listOf(tr("自动", "Auto"), "max_completion", "max_tokens"),
                selectedIndex = selectedIndex,
                onSelect = { idx -> onChange(compat.copy(maxTokensField = options[idx].first)) },
            )
        }

        CompatTriStateRow(
            label = tr("支持 developer 角色（supportsDeveloperRole）", "Developer Role (supportsDeveloperRole)"),
            value = compat.supportsDeveloperRole,
            onChange = { onChange(compat.copy(supportsDeveloperRole = it)) },
        )
        CompatTriStateRow(
            label = tr("支持 reasoning_effort（supportsReasoningEffort）", "Reasoning Effort (supportsReasoningEffort)"),
            value = compat.supportsReasoningEffort,
            onChange = { onChange(compat.copy(supportsReasoningEffort = it)) },
        )
        CompatTriStateRow(
            label = tr("支持 store 字段（supportsStore）", "Store Field (supportsStore)"),
            value = compat.supportsStore,
            onChange = { onChange(compat.copy(supportsStore = it)) },
        )

        Text(
            text = if (compat.extra.isNotEmpty()) {
                tr(
                    "其余 ${compat.extra.size} 项高级 compat 字段（${compat.extra.keys.take(3).joinToString(", ")}）将在保存时无损保留。",
                    "${compat.extra.size} additional compat field(s) (${compat.extra.keys.take(3).joinToString(", ")}) preserved lossless on save.",
                )
            } else {
                tr(
                    "更多高级兼容字段可通过「导入 / 编辑 models.json」配置，此处保存时无损保留。",
                    "Additional compat keys can be configured via Import / Edit models.json and are preserved lossless.",
                )
            },
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
            color = p.inkMuted,
        )
    }
}

@Composable
private fun CompatTriStateRow(
    label: String,
    value: Boolean?,
    onChange: (Boolean?) -> Unit,
) {
    val p = LocalCodexPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = p.inkSecondary,
        )
        val selectedIndex = when (value) {
            null -> 0
            true -> 1
            false -> 2
        }
        CodexSegmentedTrack(
            options = listOf(tr("自动", "Auto"), tr("开启", "On"), tr("关闭", "Off")),
            selectedIndex = selectedIndex,
            onSelect = { idx ->
                onChange(
                    when (idx) {
                        1 -> true
                        2 -> false
                        else -> null
                    },
                )
            },
        )
    }
}

/**
 * Standalone Single-Model Detail Editor Sheet with debounced 4-tier catalog auto-enrichment,
 * Vision / Reasoning + `thinkingLevelMap` controls, context/output presets, USD/1M pricing,
 * and per-model `compat` overrides.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CodexModelDetailEditorSheet(
    initial: ChannelBProviderForm.ModelForm,
    isNew: Boolean,
    providerApi: String,
    providerId: String,
    otherModelIds: Set<String>,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (ChannelBProviderForm.ModelForm) -> Unit,
) {
    val p = LocalCodexPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(initial) { mutableStateOf(initial) }
    val hasAdvancedInitially = remember(initial) {
        initial.api.isNotBlank() ||
            initial.baseUrl.isNotBlank() ||
            initial.hasCost ||
            initial.compat.hasUiFields ||
            initial.compat.extra.isNotEmpty()
    }
    var advancedOpen by remember(initial) { mutableStateOf(hasAdvancedInitially) }
    var userTouchedVision by remember(initial) { mutableStateOf(!isNew) }
    var userTouchedReasoning by remember(initial) { mutableStateOf(!isNew) }
    var lastAutoMatchedId by remember(initial) { mutableStateOf("") }
    var validationError by remember(initial) { mutableStateOf<String?>(null) }

    // Debounced silent 4-tier catalog match when typing a new Model ID (never clobbers user-touched flags)
    LaunchedEffect(isNew, draft.id) {
        if (!isNew) return@LaunchedEffect
        val cleanId = draft.id.trim()
        if (cleanId.length < 3 || cleanId == lastAutoMatchedId) return@LaunchedEffect
        delay(380L)
        val matched = ChannelBCatalog.defaultIndex.find(cleanId, providerId = providerId, api = providerApi)
            ?: return@LaunchedEffect
        if (draft.id.trim() != cleanId) return@LaunchedEffect
        lastAutoMatchedId = cleanId
        val ref = matched.toModelForm(overrideId = cleanId)
        val (enriched, delta) = ChannelBProviderForm.enrichModel(draft, ref)
        if (delta > 0) {
            draft = enriched.copy(
                acceptsImages = if (userTouchedVision) draft.acceptsImages else enriched.acceptsImages,
                reasoning = if (userTouchedReasoning) draft.reasoning else enriched.reasoning,
            )
        }
    }

    val hasAdvancedNow = draft.api.isNotBlank() ||
        draft.baseUrl.isNotBlank() ||
        draft.hasCost ||
        draft.compat.hasUiFields ||
        draft.compat.extra.isNotEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = p.bg,
        contentColor = p.ink,
        shape = codexSquircle(CodexRadii.Sheet),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 2.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header + live capability preview
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ModelsPageHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (isNew) tr("添加模型", "Add Model")
                            else draft.name.ifBlank { draft.id }.ifBlank { tr("编辑模型", "Edit Model") },
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TagPill(
                                if (draft.acceptsImages) tr("视觉", "Vision") else tr("纯文本", "Text"),
                                tone = if (draft.acceptsImages) p.accent else null,
                            )
                            if (draft.reasoning) TagPill(tr("深度思考", "Reasoning"), tone = p.accent)
                            contextLabel(draft.contextWindow.trim().toLongOrNull())?.let {
                                TagPill(tr("$it 上下文", "$it ctx"))
                            }
                            contextLabel(draft.maxTokens.trim().toLongOrNull())?.let {
                                TagPill(tr("输出 $it", "Out $it"))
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

                // 1. Identity
                ModelsSectionLabel(tr("模型标识", "Identity"))
                ModelsCard {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LabeledField(
                            label = tr("模型 ID", "Model ID"),
                            value = draft.id,
                            placeholder = "gpt-5.4 / claude-sonnet-4-6 / deepseek-chat",
                            keyboardType = KeyboardType.Ascii,
                            clearable = true,
                            error = if (draft.id.trim().isNotEmpty() && draft.id.trim() in otherModelIds) {
                                tr("当前供应商已存在同名模型 ID", "Duplicate model ID in this provider")
                            } else null,
                        ) { draft = draft.copy(id = it) }
                        LabeledField(
                            label = tr("显示名（可选）", "Display Name (optional)"),
                            value = draft.name,
                            placeholder = tr("留空则直接展示模型 ID", "Defaults to Model ID if blank"),
                            monospace = false,
                            clearable = true,
                        ) { draft = draft.copy(name = it) }
                    }
                }

                // 2. Core Capabilities
                ModelsSectionLabel(tr("核心能力", "Capabilities"))
                ModelsCard {
                    Column {
                        ModelsToggleRow(
                            title = tr("支持视觉图片输入", "Accepts Images (Vision)"),
                            supporting = tr(
                                "开启后允许发送图片给该模型（input: [text, image]）",
                                "Allows sending images to this model (input: [text, image])",
                            ),
                            checked = draft.acceptsImages,
                            onCheckedChange = {
                                userTouchedVision = true
                                draft = draft.copy(acceptsImages = it)
                            },
                        )
                        ModelsDivider()
                        ModelsToggleRow(
                            title = tr("支持深度思考（推理模型）", "Reasoning Model"),
                            supporting = tr(
                                "开启后自动向网关传递 reasoning_effort / thinking 参数；非推理模型请关闭",
                                "Forwards reasoning_effort / thinking params to upstream; keep off for standard chat models",
                            ),
                            checked = draft.reasoning,
                            onCheckedChange = {
                                userTouchedReasoning = true
                                draft = draft.copy(reasoning = it)
                            },
                        )
                        if (draft.reasoning) {
                            ModelsDivider()
                            val effectiveLevels = ChannelBProviderForm.effectiveThinkingLevels(draft.thinkingLevelMap)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = tr("思考档位（thinkingLevelMap）", "Thinking Levels"),
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                        color = p.inkSecondary,
                                    )
                                    if (draft.thinkingLevelMap.isNotEmpty()) {
                                        Text(
                                            text = tr("恢复默认", "Reset"),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = p.accent,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { draft = draft.copy(thinkingLevelMap = emptyMap()) }
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ChannelBProviderForm.MODEL_THINKING_LEVELS.forEach { lvl ->
                                        CodexChip(
                                            text = thinkingLevelLabel(lvl),
                                            selected = lvl in effectiveLevels,
                                            onClick = {
                                                draft = draft.copy(
                                                    thinkingLevelMap = ChannelBProviderForm.toggleThinkingLevel(draft.thinkingLevelMap, lvl),
                                                )
                                            },
                                        )
                                    }
                                }
                                Text(
                                    text = tr("默认开启 off–high，点选 xhigh / max 解锁扩展档位", "off–high enabled by default; tap xhigh / max for extended tiers"),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = p.inkMuted,
                                )
                            }
                        }
                    }
                }

                // 3. Context & Output Limits
                ModelsSectionLabel(tr("上下文与输出额度", "Context & Output Limits"))
                ModelsCard {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LabeledField(
                                label = tr("上下文窗口（tokens）", "Context Window (tokens)"),
                                value = draft.contextWindow,
                                placeholder = "128000",
                                keyboardType = KeyboardType.Number,
                                clearable = true,
                            ) { draft = draft.copy(contextWindow = it) }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CONTEXT_WINDOW_PRESETS.forEach { (label, tokens) ->
                                    CodexChip(
                                        text = label,
                                        selected = draft.contextWindow.trim() == tokens,
                                        onClick = { draft = draft.copy(contextWindow = tokens) },
                                    )
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LabeledField(
                                label = tr("最大输出（maxTokens）", "Max Output (maxTokens)"),
                                value = draft.maxTokens,
                                placeholder = "16384",
                                keyboardType = KeyboardType.Number,
                                clearable = true,
                            ) { draft = draft.copy(maxTokens = it) }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                MAX_OUTPUT_PRESETS.forEach { (label, tokens) ->
                                    CodexChip(
                                        text = label,
                                        selected = draft.maxTokens.trim() == tokens,
                                        onClick = { draft = draft.copy(maxTokens = tokens) },
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Advanced (collapsible: API/URL override, pricing, per-model compat)
                ModelsCard(accent = advancedOpen) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { advancedOpen = !advancedOpen }
                                .padding(horizontal = ModelsCardPadding, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = tr("进阶参数（单模型覆盖 · 价格 · compat）", "Advanced (Overrides · Pricing · compat)"),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                    )
                                    if (hasAdvancedNow) TagPill(tr("已配置", "Configured"), tone = p.accent)
                                }
                                Text(
                                    text = tr("为单个模型覆盖协议/地址、百万 token 价格或兼容开关", "Override API/URL, USD/1M pricing, or compat per model"),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                    color = p.inkMuted,
                                )
                            }
                            Text(
                                text = if (advancedOpen) tr("收起", "Hide") else tr("展开", "Show"),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (advancedOpen) p.accent else p.inkMuted,
                            )
                        }
                        if (advancedOpen) {
                            ModelsDivider()
                            Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LabeledField(
                                        label = tr("协议覆盖", "API Override"),
                                        value = draft.api,
                                        placeholder = providerApi.ifBlank { "openai-completions" },
                                        modifier = Modifier.weight(1f),
                                        keyboardType = KeyboardType.Ascii,
                                        clearable = true,
                                    ) { draft = draft.copy(api = it) }
                                    LabeledField(
                                        label = tr("地址覆盖", "URL Override"),
                                        value = draft.baseUrl,
                                        placeholder = tr("沿用供应商", "Inherits"),
                                        modifier = Modifier.weight(1f),
                                        keyboardType = KeyboardType.Uri,
                                        clearable = true,
                                    ) { draft = draft.copy(baseUrl = it) }
                                }
                                Text(
                                    text = tr("价格（美元 / 百万 token，需同时填写输入与输出）", "Pricing (USD / 1M tokens; input & output required together)"),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                    color = p.inkMuted,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LabeledField(
                                        label = tr("输入", "Input"),
                                        value = draft.costInput,
                                        placeholder = "3",
                                        modifier = Modifier.weight(1f),
                                        keyboardType = KeyboardType.Decimal,
                                        clearable = true,
                                    ) { draft = draft.copy(costInput = it) }
                                    LabeledField(
                                        label = tr("输出", "Output"),
                                        value = draft.costOutput,
                                        placeholder = "15",
                                        modifier = Modifier.weight(1f),
                                        keyboardType = KeyboardType.Decimal,
                                        clearable = true,
                                    ) { draft = draft.copy(costOutput = it) }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LabeledField(
                                        label = tr("缓存读", "Cache Read"),
                                        value = draft.costCacheRead,
                                        placeholder = "0.3",
                                        modifier = Modifier.weight(1f),
                                        keyboardType = KeyboardType.Decimal,
                                        clearable = true,
                                    ) { draft = draft.copy(costCacheRead = it) }
                                    LabeledField(
                                        label = tr("缓存写", "Cache Write"),
                                        value = draft.costCacheWrite,
                                        placeholder = "3.75",
                                        modifier = Modifier.weight(1f),
                                        keyboardType = KeyboardType.Decimal,
                                        clearable = true,
                                    ) { draft = draft.copy(costCacheWrite = it) }
                                }
                                LabeledField(
                                    label = tr("图片输出（可选 · imageOutput）", "Image Output (optional)"),
                                    value = draft.costImageOutput,
                                    placeholder = tr("留空沿用输出价", "Defaults to output rate"),
                                    keyboardType = KeyboardType.Decimal,
                                    clearable = true,
                                ) { draft = draft.copy(costImageOutput = it) }
                            }
                            ModelsDivider()
                            CompatEditorFields(
                                compat = draft.compat,
                                onChange = { draft = draft.copy(compat = it) },
                                modifier = Modifier.padding(ModelsCardPadding),
                            )
                        }
                    }
                }

                validationError?.let { msg ->
                    FormBanner(
                        text = msg,
                        tone = p.danger,
                        icon = Lucide.X,
                        onDismiss = { validationError = null },
                        modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                    )
                }
            }

            // Sticky bottom action bar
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
                    if (onDelete != null) {
                        DestructiveAction(text = tr("删除", "Delete"), onClick = onDelete)
                    }
                    SecondaryAction(text = tr("取消", "Cancel"), onClick = onDismiss)
                    PrimaryAction(
                        text = if (isNew) tr("添加到列表", "Add Model") else tr("完成编辑", "Done"),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val cleanId = draft.id.trim()
                            if (cleanId.isEmpty()) {
                                validationError = tr("模型 ID 不能为空。", "Model ID cannot be empty.")
                                return@PrimaryAction
                            }
                            if (cleanId in otherModelIds) {
                                validationError = tr("当前供应商已存在同名模型「$cleanId」。", "Duplicate model ID \"$cleanId\".")
                                return@PrimaryAction
                            }
                            val check = ChannelBProviderForm(
                                id = "check",
                                baseUrl = "https://example.com/v1",
                                models = listOf(draft.copy(id = cleanId)),
                            ).toJson()
                            if (check is ChannelBProviderForm.SaveResult.Invalid) {
                                validationError = check.message
                                return@PrimaryAction
                            }
                            onSave(draft.copy(id = cleanId))
                        },
                    )
                }
            }
        }
    }
}

/**
 * Multi-select Probed Models Importer Sheet (search, All/New/Vision/Reasoning filter chips,
 * select-all, capability & price badges, and one-tap batch import).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CodexProbeModelsSheet(
    endpoint: String,
    models: List<ChannelBCatalog.ProbedModel>,
    existingIds: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<ChannelBCatalog.ProbedModel>) -> Unit,
) {
    val p = LocalCodexPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember(models) { mutableStateOf("") }
    var filter by remember(models) { mutableStateOf(ProbeFilter.All) }
    var selectedIds by remember(models) { mutableStateOf<Set<String>>(emptySet()) }

    val availableCount = remember(models, existingIds) { models.count { it.id !in existingIds } }
    val visionCount = remember(models) { models.count { it.acceptsImages == true } }
    val reasoningCount = remember(models) { models.count { it.reasoning == true } }
    val hasOverlap = availableCount < models.size

    val filtered = remember(models, query, filter, existingIds) {
        val q = query.trim().lowercase()
        models.filter { m ->
            val passFilter = when (filter) {
                ProbeFilter.All -> true
                ProbeFilter.OnlyNew -> m.id !in existingIds
                ProbeFilter.Vision -> m.acceptsImages == true
                ProbeFilter.Reasoning -> m.reasoning == true
            }
            passFilter && (q.isEmpty() || m.id.lowercase().contains(q) || (m.name?.lowercase()?.contains(q) == true))
        }
    }
    val selectableFilteredIds = remember(filtered, existingIds) {
        filtered.mapNotNull { m -> m.id.takeIf { it !in existingIds } }
    }
    val allFilteredSelected = selectableFilteredIds.isNotEmpty() && selectableFilteredIds.all { it in selectedIds }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = p.bg,
        contentColor = p.ink,
        shape = codexSquircle(CodexRadii.Sheet),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.88f)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ModelsPageHorizontal, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = tr("选择要导入的模型", "Select Models to Import"),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                            color = p.ink,
                        )
                        Text(
                            text = tr(
                                "发现 ${models.size} 个模型 · ${shortEndpointHost(endpoint) ?: endpoint}",
                                "Found ${models.size} models · ${shortEndpointHost(endpoint) ?: endpoint}",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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

                if (models.size >= 5) {
                    CodexSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = tr("搜索模型 ID 或名称", "Filter by model ID or name"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CodexChip(
                            text = tr("全部 (${models.size})", "All (${models.size})"),
                            selected = filter == ProbeFilter.All,
                            onClick = { filter = ProbeFilter.All },
                        )
                        if (hasOverlap) {
                            CodexChip(
                                text = tr("未添加 ($availableCount)", "New ($availableCount)"),
                                selected = filter == ProbeFilter.OnlyNew,
                                onClick = { filter = ProbeFilter.OnlyNew },
                            )
                        }
                        if (visionCount > 0) {
                            CodexChip(
                                text = tr("视觉 ($visionCount)", "Vision ($visionCount)"),
                                selected = filter == ProbeFilter.Vision,
                                onClick = { filter = ProbeFilter.Vision },
                            )
                        }
                        if (reasoningCount > 0) {
                            CodexChip(
                                text = tr("推理 ($reasoningCount)", "Reasoning ($reasoningCount)"),
                                selected = filter == ProbeFilter.Reasoning,
                                onClick = { filter = ProbeFilter.Reasoning },
                            )
                        }
                    }
                    if (selectableFilteredIds.isNotEmpty()) {
                        FormActionChip(
                            label = if (allFilteredSelected) tr("取消全选", "Clear") else tr("全选", "Select All"),
                            accent = true,
                            onClick = {
                                selectedIds = if (allFilteredSelected) {
                                    selectedIds - selectableFilteredIds.toSet()
                                } else {
                                    selectedIds + selectableFilteredIds
                                }
                            },
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(tr("没有匹配的模型", "No matching models"), color = p.inkMuted)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = ModelsPageHorizontal, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filtered, key = { it.id }) { model ->
                        val alreadyAdded = model.id in existingIds
                        val checked = model.id in selectedIds
                        val border = if (checked) p.accent.copy(alpha = 0.6f) else p.border
                        val bg = when {
                            checked -> p.accent.copy(alpha = if (p.isDark) 0.12f else 0.08f)
                            else -> p.surface
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = bg,
                            border = BorderStroke(0.5.dp, border),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !alreadyAdded) {
                                        selectedIds = if (checked) selectedIds - model.id else selectedIds + model.id
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            when {
                                                alreadyAdded -> p.surfaceWell
                                                checked -> p.accent
                                                else -> p.bg
                                            },
                                        )
                                        .border(
                                            width = if (checked) 0.dp else 1.dp,
                                            color = if (checked) p.accent else p.borderStrong,
                                            shape = RoundedCornerShape(6.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (checked || alreadyAdded) {
                                        Icon(
                                            imageVector = Lucide.Check,
                                            contentDescription = null,
                                            tint = if (alreadyAdded) p.inkMuted else p.onAccent,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = model.name?.takeIf { it.isNotBlank() } ?: model.id,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = if (alreadyAdded) p.inkMuted else p.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!model.name.isNullOrBlank() && model.name != model.id) {
                                        Text(
                                            text = model.id,
                                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                            color = p.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    val tags = buildList<Pair<String, Boolean>> {
                                        if (model.acceptsImages == true) add(tr("视觉", "Vision") to true)
                                        if (model.reasoning == true) add(tr("推理", "Reasoning") to true)
                                        model.contextWindow?.takeIf { it > 0 }?.let { add(formatCompactTokens(it) to false) }
                                        model.maxTokens?.takeIf { it > 0 }?.let { add(tr("输出 ${formatCompactTokens(it)}", "Max ${formatCompactTokens(it)}") to false) }
                                        priceLabel(model.costInput, model.costOutput)?.let { add("$it /M" to false) }
                                    }
                                    if (tags.isNotEmpty()) {
                                        TagRow(tags)
                                    }
                                }
                                if (alreadyAdded) TagPill(tr("已添加", "Added"))
                            }
                        }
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
                        text = if (selectedIds.isEmpty()) tr("请选择模型", "Select Models")
                        else tr("导入 ${selectedIds.size} 个模型", "Import ${selectedIds.size} Model(s)"),
                        enabled = selectedIds.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val picked = models.filter { it.id in selectedIds && it.id !in existingIds }
                            onConfirm(picked)
                        },
                    )
                }
            }
        }
    }
}

/** Compact model summary row inside `CodexProviderFormSheet`. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConfiguredModelRow(
    model: ChannelBProviderForm.ModelForm,
    index: Int,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val hasAdvanced = model.api.isNotBlank() ||
        model.baseUrl.isNotBlank() ||
        model.compat.hasUiFields ||
        model.compat.extra.isNotEmpty()
    val ctxLong = model.contextWindow.trim().toLongOrNull()?.takeIf { it > 0 }
    val maxOutLong = model.maxTokens.trim().toLongOrNull()?.takeIf { it > 0 }
    val price = priceLabel(model.costInput.trim().toDoubleOrNull(), model.costOutput.trim().toDoubleOrNull())

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = model.name.ifBlank { model.id }.ifBlank { tr("新模型 #${index + 1}", "New Model #${index + 1}") },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (model.id.isNotBlank() && model.name.isNotBlank() && model.name != model.id) {
                Text(
                    text = model.id,
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val pills = buildList<Pair<String, Boolean>> {
                if (model.acceptsImages) add(tr("视觉", "Vision") to true)
                model.extraInputModalities.forEach { add(it to false) }
                if (model.reasoning) {
                    val eff = ChannelBProviderForm.effectiveThinkingLevels(model.thinkingLevelMap)
                    val ext = buildList {
                        if ("xhigh" in eff) add("xhigh")
                        if ("max" in eff) add("max")
                    }.joinToString("/")
                    val label = if (ext.isNotEmpty()) tr("推理 · $ext", "Reasoning · $ext") else tr("推理", "Reasoning")
                    add(label to true)
                }
                contextLabel(ctxLong)?.let { add(tr("$it 上下文", "$it ctx") to false) }
                contextLabel(maxOutLong)?.let { add(tr("输出 $it", "Out $it") to false) }
                price?.let { add("$it /M" to false) }
                if (hasAdvanced) add(tr("已调优", "Tuned") to false)
            }
            if (pills.isNotEmpty()) {
                TagRow(pills)
            } else {
                Text(
                    text = tr("纯文本", "Text only"),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = p.inkMuted,
                )
            }
        }
        Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
    }
}
