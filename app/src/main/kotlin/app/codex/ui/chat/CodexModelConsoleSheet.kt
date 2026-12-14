package app.codex.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.models.ChannelBRepository
import app.codex.protocol.CodexSessionState
import app.codex.protocol.ReasoningEffort
import app.codex.protocol.ServiceTier
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexModelsController
import app.codex.ui.models.CodexSegmentedTrack
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.ModelFacts
import app.codex.ui.models.ModelRow
import app.codex.ui.models.ModelsCard
import app.codex.ui.models.ModelsDivider
import app.codex.ui.models.ModelsPageHorizontal
import app.codex.ui.models.ModelsSectionLabel
import app.codex.ui.models.TagPill
import app.codex.ui.models.activatePiModel
import app.codex.ui.models.toModelFacts
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.X

/**
 * Clean Codex Desktop Model, dynamic Reasoning Effort detent rail, Collaboration Modes,
 * Persistent & Service Tier, and Context Token Ring popover console.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CodexModelConsoleSheet(
    session: CodexSessionState,
    chatUi: CodexChatController.ChatUiState,
    haptics: CodexHaptics,
    onSelectEffort: (ReasoningEffort) -> Unit,
    onTogglePersistent: () -> Unit,
    onSelectServiceTier: (ServiceTier?) -> Unit,
    onOpenFullModelsHub: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val modelsUi by CodexModelsController.shared.state.collectAsState()

    LaunchedEffect(Unit) {
        CodexModelsController.shared.refresh(ctx)
        CodexChatController.shared.loadModelConsoleMetadata()
    }

    val activeModelId = session.activeModel ?: modelsUi.activeModelId
    val activeProviderId = session.activeModelProvider ?: modelsUi.activeProviderId
    val activeModelMeta = remember(modelsUi.nativeModels, activeModelId) {
        modelsUi.nativeModels.firstOrNull { it.model == activeModelId }
    }

    // Drive effort stops dynamically from ModelInfo.supportedReasoningEfforts when present
    val effortStops = remember(activeModelMeta) {
        val supported = activeModelMeta?.supportedReasoningEfforts
            ?.map { opt -> opt.reasoningEffort }
            ?.filter { it != ReasoningEffort.Persistent }
            ?.distinct()
            .orEmpty()
        val list = if (supported.size >= 2) supported else listOf(
            ReasoningEffort.None,
            ReasoningEffort.Low,
            ReasoningEffort.Medium,
            ReasoningEffort.High,
            ReasoningEffort.XHigh,
        )
        list.map { it to effortLabel(it) }
    }

    val usedTokens = session.tokenUsage?.total?.totalTokens ?: 0L
    val maxWindow = session.tokenUsage?.modelContextWindow?.takeIf { it > 0L } ?: 258_000L
    val ringFraction = (usedTokens.toFloat() / maxWindow.toFloat()).coerceIn(0f, 1f)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = p.bg,
        contentColor = p.ink,
        shape = codexSquircle(CodexRadii.Sheet),
    ) {
        // Pinned / Scoped Models first when configured
        val providerNames = remember(modelsUi.piCatalog, modelsUi.channelBProviders) {
            buildMap<String, String> {
                modelsUi.piCatalog?.providers?.forEach { put(it.id.lowercase(), it.name.ifBlank { it.id }) }
                modelsUi.channelBProviders.forEach { put(it.id.lowercase(), it.name.ifBlank { it.id }) }
            }
        }
        val allChannelBModels = remember(modelsUi.piCatalog, modelsUi.channelBProviders, providerNames) {
            val seen = HashSet<String>()
            buildList {
                modelsUi.piCatalog?.models?.filter { it.available }?.forEach { pm ->
                    val k = "${pm.provider}/${pm.id}".lowercase()
                    if (seen.add(k)) {
                        add(pm.toModelFacts(providerNames[pm.provider.lowercase()] ?: pm.provider))
                    }
                }
                modelsUi.channelBProviders.forEach { prov ->
                    prov.models.forEach { m ->
                        val k = "${prov.id}/${m.id}".lowercase()
                        if (seen.add(k)) add(m.toModelFacts(prov))
                    }
                }
            }
        }
        val allNativeFacts = remember(modelsUi.nativeModels) {
            modelsUi.nativeModels.map { m ->
                ModelFacts(
                    providerId = "openai",
                    providerName = "OpenAI",
                    id = m.model,
                    name = m.displayName.ifBlank { m.model },
                    reasoning = m.supportedReasoningEfforts.isNotEmpty(),
                    images = m.inputModalities.any { it.equals("image", ignoreCase = true) },
                    contextWindow = null,
                    isNativeChannelA = true,
                )
            }
        }
        val scopedModelFacts = remember(modelsUi.piPrefs.scopedModels, allNativeFacts, allChannelBModels) {
            val byKey = (allNativeFacts + allChannelBModels).associateBy { it.compositeKey.lowercase() }
            modelsUi.piPrefs.scopedModels.mapNotNull { byKey[it.lowercase()] }
        }


        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(top = 2.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header + Circular Context Token Ring
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ModelsPageHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(modifier = Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        val ringColor = when {
                            ringFraction >= 0.85f -> p.danger
                            ringFraction >= 0.65f -> p.warning
                            else -> p.accent
                        }
                        Canvas(modifier = Modifier.size(38.dp)) {
                            val stroke = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                            drawArc(
                                color = p.borderStrong,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = stroke,
                            )
                            drawArc(
                                color = ringColor,
                                startAngle = -90f,
                                sweepAngle = (360f * ringFraction).coerceAtLeast(if (usedTokens > 0L) 10f else 0f),
                                useCenter = false,
                                style = stroke,
                            )
                        }
                        Text(
                            text = "${(ringFraction * 100).toInt()}%",
                            style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                            color = p.ink,
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = activeModelId.ifBlank { tr("模型与推理", "Model & Reasoning") },
                            style = MaterialTheme.typography.titleMedium,
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = tr(
                                "上下文 ${formatShortK(usedTokens)} / ${formatShortK(maxWindow)} tok",
                                "Context ${formatShortK(usedTokens)} / ${formatShortK(maxWindow)} tok",
                            ),
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.inkMuted,
                        )
                    }
                    FormActionChip(
                        label = tr("配置", "Configure"),
                        icon = Lucide.SlidersHorizontal,
                        onClick = {
                            onDismiss()
                            onOpenFullModelsHub()
                        },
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
            }

            // Dynamic Effort Detent Rail + ∞ Persistent + Service Tier + Collaboration Modes
            item(key = "effort_console") {
                ModelsCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("推理深度", "Reasoning Effort"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = p.ink,
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (chatUi.persistentMode) p.infoSoft else p.surfaceWell,
                                border = BorderStroke(0.5.dp, if (chatUi.persistentMode) p.info else p.border),
                                modifier = Modifier.clickable {
                                    haptics.sliderTick(2)
                                    onTogglePersistent()
                                },
                            ) {
                                Text(
                                    text = if (chatUi.persistentMode) tr("∞ 持久思考", "∞ Persistent On")
                                    else tr("∞ 持久", "∞ Persistent"),
                                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                    color = if (chatUi.persistentMode) p.info else p.inkSecondary,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(p.surfaceWell)
                                .border(0.5.dp, p.border, RoundedCornerShape(12.dp))
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            effortStops.forEach { (eff, label) ->
                                val selected = !chatUi.persistentMode && chatUi.effort == eff
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (selected) p.surfaceRaised else androidx.compose.ui.graphics.Color.Transparent)
                                        .then(
                                            if (selected) Modifier.border(0.5.dp, p.accent.copy(alpha = 0.6f), RoundedCornerShape(9.dp))
                                            else Modifier,
                                        )
                                        .clickable {
                                            haptics.sliderTick(2)
                                            onSelectEffort(eff)
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            fontSize = 11.sp,
                                        ),
                                        color = if (selected) p.accent else p.inkSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = tr("服务档位", "Service Tier"),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.inkMuted,
                            )
                            val tierIndex = when (chatUi.serviceTier) {
                                ServiceTier.Fast -> 1
                                ServiceTier.Flex -> 2
                                else -> 0
                            }
                            CodexSegmentedTrack(
                                options = listOf(tr("标准", "Standard"), tr("极速 Fast", "Fast"), tr("省流 Flex", "Flex")),
                                selectedIndex = tierIndex,
                                onSelect = { idx ->
                                    haptics.sliderTick(2)
                                    onSelectServiceTier(
                                        when (idx) {
                                            1 -> ServiceTier.Fast
                                            2 -> ServiceTier.Flex
                                            else -> null
                                        },
                                    )
                                },
                            )
                        }

                        if (chatUi.collaborationModes.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    text = tr("协作模式", "Collaboration Mode"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = p.inkMuted,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    chatUi.collaborationModes.forEach { cm ->
                                        val isSel = (chatUi.selectedCollaborationMode == cm.name) ||
                                            (chatUi.selectedCollaborationMode == null && cm.mode.equals(if (chatUi.planMode) "plan" else "default", ignoreCase = true))
                                        CodexChip(
                                            text = cm.name.ifBlank { cm.mode ?: "Default" },
                                            selected = isSel,
                                            onClick = {
                                                CodexChatController.shared.selectCollaborationMode(cm.name)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (scopedModelFacts.isNotEmpty()) {
                item(key = "scoped_hdr") {
                    ModelsSectionLabel(tr("常用循环模型（${scopedModelFacts.size}）", "Scoped Models (${scopedModelFacts.size})"))
                }
                item(key = "scoped_list") {
                    ModelsCard {
                        Column {
                            scopedModelFacts.forEachIndexed { idx, fact ->
                                if (idx > 0) ModelsDivider(startIndent = 14.dp)
                                val nativeProv = modelsState.activeNativeProviderId.ifBlank { "openai" }
                                val expectedProv = if (fact.isNativeChannelA) fact.providerId.ifBlank { nativeProv } else ChannelBRepository.codexProviderIdFor(fact.providerId)
                                val isCurrent = activeModelId == fact.id &&
                                    (activeProviderId.equals(expectedProv, ignoreCase = true) ||
                                        (fact.isNativeChannelA && activeProviderId.isBlank()) ||
                                        activeProviderId.equals(fact.providerId, ignoreCase = true))
                                ModelRow(
                                    model = fact,
                                    current = isCurrent,
                                    selected = isCurrent,
                                    showProvider = fact.providerName,
                                    onClick = {
                                        if (fact.isNativeChannelA) {
                                            CodexModelsController.shared.selectNativeModel(ctx, fact.id, expectedProv)
                                        } else {
                                            CodexModelsController.shared.activatePiModel(ctx, fact.providerId, fact.providerName, fact.id)
                                        }
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Native models (clean Codex Desktop naming)
            if (allNativeFacts.isNotEmpty()) {
                item(key = "ca_hdr") {
                    ModelsSectionLabel(tr("Codex 模型（${allNativeFacts.size}）", "Codex Models (${allNativeFacts.size})"))
                }
                item(key = "ca_list") {
                    ModelsCard {
                        Column {
                            allNativeFacts.forEachIndexed { idx, fact ->
                                if (idx > 0) ModelsDivider(startIndent = 14.dp)
                                val nativeProv = modelsState.activeNativeProviderId.ifBlank { "openai" }
                                val isCurrent = activeModelId == fact.id &&
                                    (activeProviderId.equals(nativeProv, ignoreCase = true) || activeProviderId.isBlank())
                                ModelRow(
                                    model = fact,
                                    current = isCurrent,
                                    selected = isCurrent,
                                    onClick = {
                                        CodexModelsController.shared.selectNativeModel(ctx, fact.id, nativeProv)
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Connected Pi-AI & Custom provider models (built-in OAuth/API-key + custom models.json)
            if (allChannelBModels.isNotEmpty()) {
                item(key = "cb_hdr") {
                    ModelsSectionLabel(tr("已连接的 Pi-AI / 自定义模型（${allChannelBModels.size}）", "Pi-AI & Custom Models (${allChannelBModels.size})"))
                }
                item(key = "cb_list") {
                    ModelsCard {
                        Column {
                            allChannelBModels.take(60).forEachIndexed { idx, fact ->
                                if (idx > 0) ModelsDivider(startIndent = 14.dp)
                                val codexId = ChannelBRepository.codexProviderIdFor(fact.providerId)
                                val isCurrent = activeModelId == fact.id &&
                                    (activeProviderId.equals(codexId, ignoreCase = true) ||
                                        activeProviderId.equals(fact.providerId, ignoreCase = true))
                                ModelRow(
                                    model = fact,
                                    current = isCurrent,
                                    selected = isCurrent,
                                    showProvider = fact.providerName,
                                    onClick = {
                                        CodexModelsController.shared.activatePiModel(ctx, fact.providerId, fact.providerName, fact.id)
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (allChannelBModels.isEmpty() && allNativeFacts.isEmpty()) {
                item(key = "empty_models") {
                    ModelsCard(
                        onClick = {
                            onDismiss()
                            onOpenFullModelsHub()
                        },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Lucide.Cpu, null, tint = p.accent, modifier = Modifier.size(18.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tr("登录账号或添加模型供应商", "Sign In or Configure Providers"), style = MaterialTheme.typography.bodyMedium, color = p.ink)
                                Text(tr("在设置中管理账号登录与 Pi-AI 模型供应商", "Manage sign-in and Pi-AI model providers in Settings"), style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                            }
                            TagPill(tr("打开", "Open"), tone = p.accent)
                        }
                    }
                }
            }
        }
    }
}

private fun parseEffort(raw: String): ReasoningEffort? = when (raw.trim().lowercase()) {
    "none" -> ReasoningEffort.None
    "minimal" -> ReasoningEffort.Minimal
    "low" -> ReasoningEffort.Low
    "medium" -> ReasoningEffort.Medium
    "high" -> ReasoningEffort.High
    "xhigh" -> ReasoningEffort.XHigh
    "max" -> ReasoningEffort.Max
    "ultra" -> ReasoningEffort.Ultra
    "persistent" -> ReasoningEffort.Persistent
    else -> null
}

private fun effortLabel(e: ReasoningEffort): String = when (e) {
    ReasoningEffort.None -> tr("极速", "Instant")
    ReasoningEffort.Minimal -> tr("极轻", "Min")
    ReasoningEffort.Low -> tr("轻度", "Low")
    ReasoningEffort.Medium -> tr("均衡", "Med")
    ReasoningEffort.High -> tr("深度", "High")
    ReasoningEffort.XHigh -> tr("超深", "XHigh")
    ReasoningEffort.Max -> tr("极限", "Max")
    ReasoningEffort.Ultra -> tr("极致", "Ultra")
    ReasoningEffort.Persistent -> "∞"
}

private fun formatShortK(tokens: Long): String = when {
    tokens >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> "${tokens / 1_000L}k"
    else -> tokens.toString()
}
