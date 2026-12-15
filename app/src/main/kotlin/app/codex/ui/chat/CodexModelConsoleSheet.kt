package app.codex.ui.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.models.ChannelBRepository
import app.codex.protocol.CodexSessionState
import app.codex.protocol.ReasoningEffort
import app.codex.protocol.ServiceTier
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.codexSpecularRim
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
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Infinity
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.X
import kotlin.math.roundToInt

/**
 * Codex Desktop-aligned Model, Stepped Reasoning Effort Slider (+ ∞ Persistent lock),
 * Collaboration Modes, Service Tier, and Context Token Ring (+ 1-tap Compact) console.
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
    val activeModelDisplayName = activeModelMeta?.displayName?.takeIf { it.isNotBlank() }
        ?: activeModelId.takeIf { it.isNotBlank() }?.let(::formatShortModelName)
        ?: tr("默认模型", "Default Model")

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

    val usedTokens = session.tokenUsage?.last?.totalTokens?.takeIf { it > 0L } ?: session.tokenUsage?.total?.totalTokens ?: 0L
    val maxWindow = session.tokenUsage?.modelContextWindow?.takeIf { it > 0L } ?: 258_000L
    val ringFraction = (usedTokens.toFloat() / maxWindow.toFloat()).coerceIn(0f, 1f)

    CodexDesktopSheet(
        onDismiss = onDismiss,
        maxHeightFraction = 0.92f,
        showHeader = false,
        contentPaddingHorizontal = 0.dp,
    ) {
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
            // Header + Circular Context Token Ring + 1-Tap Compact Context
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ModelsPageHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                            text = activeModelDisplayName,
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
                    if (usedTokens > 0L && session.activeThreadId != null) {
                        FormActionChip(
                            label = tr("压缩", "Compact"),
                            icon = Lucide.Archive,
                            onClick = {
                                haptics.sliderTick(1)
                                CodexChatController.shared.compactActiveThread()
                                onDismiss()
                            },
                        )
                    }
                    FormActionChip(
                        label = tr("配置", "Config"),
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

            // Official Codex Desktop Stepped Reasoning Slider + ∞ Persistent Toggle
            item(key = "effort_console") {
                Column(
                    modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CodexSteppedReasoningSlider(
                        stops = effortStops,
                        currentEffort = chatUi.effort,
                        persistentMode = chatUi.persistentMode,
                        modelSubtitle = activeModelDisplayName,
                        haptics = haptics,
                        onSelectEffort = onSelectEffort,
                        onTogglePersistent = onTogglePersistent,
                        onTapModelSubtitle = {
                            onDismiss()
                            onOpenFullModelsHub()
                        },
                    )

                    // Service Tier & Collaboration Modes Card
                    ModelsCard {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                        haptics.sliderTick(idx)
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

                            if (chatUi.permissionProfiles.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(
                                        text = tr("权限配置档", "Permission Profile"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = p.inkMuted,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        CodexChip(
                                            text = tr("默认", "Default"),
                                            selected = chatUi.selectedPermissionProfile.isNullOrBlank(),
                                            onClick = { CodexChatController.shared.setPermissionProfile(null) },
                                        )
                                        chatUi.permissionProfiles.forEach { prof ->
                                            val isSel = chatUi.selectedPermissionProfile == prof.id
                                            CodexChip(
                                                text = prof.id,
                                                selected = isSel,
                                                onClick = { CodexChatController.shared.setPermissionProfile(prof.id) },
                                            )
                                        }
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
                                val nativeProv = modelsUi.activeNativeProviderId.ifBlank { "openai" }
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
                                val nativeProv = modelsUi.activeNativeProviderId.ifBlank { "openai" }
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

/**
 * 1:1 Official Codex Desktop Stepped Reasoning Effort Slider:
 * - Elevated dark rounded pill surface with specular top rim
 * - Top header row: effort sparkle icon | centered bold Effort Title + Model Subtitle > | ∞ Persistent lock pill
 * - Full-width pill track with electric Codex Blue (#339CFF) active fill + subtle luminous glow,
 *   discrete tick dots at each detent, and large crisp white circular thumb with magnetic spring snap
 * - Progressive linear-motor haptics (`sliderTick(tierIndex)` scales from Instant -> Ultra;
 *   `persistentLock()` PWLE envelope on ∞ lock)
 */
@Composable
internal fun CodexSteppedReasoningSlider(
    stops: List<Pair<ReasoningEffort, String>>,
    currentEffort: ReasoningEffort,
    persistentMode: Boolean,
    modelSubtitle: String,
    haptics: CodexHaptics,
    onSelectEffort: (ReasoningEffort) -> Unit,
    onTogglePersistent: () -> Unit,
    onTapModelSubtitle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val safeStops = if (stops.size >= 2) stops else listOf(
        ReasoningEffort.None to effortLabel(ReasoningEffort.None),
        ReasoningEffort.Low to effortLabel(ReasoningEffort.Low),
        ReasoningEffort.Medium to effortLabel(ReasoningEffort.Medium),
        ReasoningEffort.High to effortLabel(ReasoningEffort.High),
        ReasoningEffort.XHigh to effortLabel(ReasoningEffort.XHigh),
    )
    val lastIndex = (safeStops.size - 1).coerceAtLeast(1)
    val currentIndex = safeStops.indexOfFirst { it.first == currentEffort }.let { if (it >= 0) it else lastIndex / 2 }

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(currentIndex.toFloat() / lastIndex.toFloat()) }
    var lastHapticIndex by remember(safeStops.size) { mutableStateOf(currentIndex) }

    val targetFraction = when {
        persistentMode -> 1f
        isDragging -> dragFraction
        else -> currentIndex.toFloat() / lastIndex.toFloat()
    }
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction.coerceIn(0f, 1f),
        animationSpec = if (isDragging) {
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "reasoningSliderFraction",
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.14f else 1.0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "reasoningThumbScale",
    )
    val activeFillColor by animateColorAsState(
        targetValue = if (persistentMode) p.info else p.accent,
        label = "reasoningFillColor",
    )

    val displayedTitle = if (persistentMode) {
        tr("∞ 持久推理", "Persistent")
    } else {
        effortDisplayTitle(safeStops[currentIndex].first)
    }

    val cardShape = codexSquircle(18.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(p.surfaceDock)
            .codexSpecularRim(shape = cardShape, isDark = p.isDark, useAgsl = true)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Top Header Row: Left Effort Icon | Centered Effort Title + Model Subtitle | Right ∞ Persistent Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(activeFillColor.copy(alpha = 0.14f))
                    .border(0.5.dp, activeFillColor.copy(alpha = 0.32f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (persistentMode) Lucide.Infinity else Lucide.Sparkles,
                    contentDescription = null,
                    tint = activeFillColor,
                    modifier = Modifier.size(16.dp),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
                    .clip(codexSquircle(10.dp))
                    .clickable(onClick = onTapModelSubtitle)
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = displayedTitle,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    ),
                    color = if (persistentMode) p.info else p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = modelSubtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Lucide.ChevronRight,
                        contentDescription = null,
                        tint = p.inkMuted,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }

            // Right ∞ Persistent Lock Toggle
            Surface(
                shape = CircleShape,
                color = if (persistentMode) p.info else p.surfaceWell,
                border = BorderStroke(0.75.dp, if (persistentMode) p.info else p.border),
                modifier = Modifier
                    .size(34.dp)
                    .clickable {
                        haptics.persistentLock()
                        onTogglePersistent()
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Lucide.Infinity,
                        contentDescription = tr("持久思考模式", "Persistent Mode"),
                        tint = if (persistentMode) Color.White else p.inkSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }

        // Official Codex Desktop Stepped Track (Recessed Pill + Electric Blue Fill + Tick Dots + White Thumb)
        val trackBg = p.surfaceWell
        val trackBorder = p.border
        val inactiveDot = p.inkMuted.copy(alpha = 0.45f)
        val activeDot = Color.White.copy(alpha = 0.60f)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .pointerInput(safeStops, persistentMode) {
                    detectTapGestures { offset ->
                        val pad = 14.dp.toPx()
                        val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                        val frac = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                        val idx = (frac * lastIndex).roundToInt().coerceIn(0, lastIndex)
                        lastHapticIndex = idx
                        haptics.sliderTick(idx)
                        onSelectEffort(safeStops[idx].first)
                    }
                }
                .pointerInput(safeStops, persistentMode) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            val pad = 14.dp.toPx()
                            val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                            val frac = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                            dragFraction = frac
                            val idx = (frac * lastIndex).roundToInt().coerceIn(0, lastIndex)
                            if (idx != lastHapticIndex || persistentMode) {
                                lastHapticIndex = idx
                                haptics.sliderTick(idx)
                                onSelectEffort(safeStops[idx].first)
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                        },
                        onDragCancel = {
                            isDragging = false
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val pad = 14.dp.toPx()
                            val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                            val frac = ((change.position.x - pad) / usable).coerceIn(0f, 1f)
                            dragFraction = frac
                            val idx = (frac * lastIndex).roundToInt().coerceIn(0, lastIndex)
                            if (idx != lastHapticIndex || persistentMode) {
                                lastHapticIndex = idx
                                haptics.sliderTick(idx)
                                onSelectEffort(safeStops[idx].first)
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(38.dp)) {
                val padX = 14.dp.toPx()
                val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                val centerY = size.height / 2f
                val trackH = 12.dp.toPx()
                val trackRadius = CornerRadius(trackH / 2f, trackH / 2f)
                val thumbX = padX + usableW * animatedFraction

                // 1. Recessed pill track
                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(padX - trackH / 2f, centerY - trackH / 2f),
                    size = Size(usableW + trackH, trackH),
                    cornerRadius = trackRadius,
                )
                drawRoundRect(
                    color = trackBorder,
                    topLeft = Offset(padX - trackH / 2f, centerY - trackH / 2f),
                    size = Size(usableW + trackH, trackH),
                    cornerRadius = trackRadius,
                    style = Stroke(width = 0.75.dp.toPx()),
                )

                // 2. Subtle outer blue glow behind active fill
                val fillW = (thumbX - (padX - trackH / 2f) + trackH / 2f).coerceIn(trackH, usableW + trackH)
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            activeFillColor.copy(alpha = 0.08f),
                            activeFillColor.copy(alpha = if (isDragging) 0.34f else 0.22f),
                        ),
                        startX = padX - trackH / 2f,
                        endX = thumbX + trackH,
                    ),
                    topLeft = Offset(padX - trackH / 2f, centerY - trackH * 0.85f),
                    size = Size(fillW, trackH * 1.7f),
                    cornerRadius = CornerRadius(trackH, trackH),
                )

                // 3. Electric Codex Blue active fill bar
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            activeFillColor.copy(alpha = 0.82f),
                            activeFillColor,
                        ),
                        startX = padX - trackH / 2f,
                        endX = thumbX + trackH / 2f,
                    ),
                    topLeft = Offset(padX - trackH / 2f, centerY - trackH / 2f),
                    size = Size(fillW, trackH),
                    cornerRadius = trackRadius,
                )

                // 4. Discrete detent tick dots along the track
                for (i in 0..lastIndex) {
                    val stopX = padX + usableW * (i.toFloat() / lastIndex.toFloat())
                    val isCovered = stopX <= thumbX + 1f
                    drawCircle(
                        color = if (isCovered) activeDot else inactiveDot,
                        radius = 2.dp.toPx(),
                        center = Offset(stopX, centerY),
                    )
                }

                // 5. Large crisp white circular thumb with contact shadow & drag halo
                val baseThumbR = 11.5.dp.toPx() * thumbScale
                if (isDragging || persistentMode) {
                    drawCircle(
                        color = activeFillColor.copy(alpha = 0.24f),
                        radius = baseThumbR + 4.5.dp.toPx(),
                        center = Offset(thumbX, centerY),
                    )
                }
                drawCircle(
                    color = Color.Black.copy(alpha = 0.28f),
                    radius = baseThumbR + 1.dp.toPx(),
                    center = Offset(thumbX, centerY + 1.5.dp.toPx()),
                )
                drawCircle(
                    color = Color.White,
                    radius = baseThumbR,
                    center = Offset(thumbX, centerY),
                )
                // Inner subtle dot indicator when ∞ Persistent is locked
                if (persistentMode) {
                    drawCircle(
                        color = activeFillColor,
                        radius = 3.5.dp.toPx(),
                        center = Offset(thumbX, centerY),
                    )
                }
            }
        }

        // Bottom Stop Labels Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            safeStops.forEachIndexed { idx, (eff, label) ->
                val selected = !persistentMode && idx == currentIndex
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = when {
                        persistentMode -> p.inkMuted.copy(alpha = 0.55f)
                        selected -> p.ink
                        else -> p.inkMuted
                    },
                    textAlign = when (idx) {
                        0 -> TextAlign.Start
                        lastIndex -> TextAlign.End
                        else -> TextAlign.Center
                    },
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            lastHapticIndex = idx
                            haptics.sliderTick(idx)
                            onSelectEffort(eff)
                        }
                        .padding(vertical = 2.dp),
                )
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

private fun effortDisplayTitle(e: ReasoningEffort): String = when (e) {
    ReasoningEffort.None -> tr("极速 · Instant", "Instant")
    ReasoningEffort.Minimal -> tr("极轻 · Minimal", "Minimal")
    ReasoningEffort.Low -> tr("轻度 · Low", "Low")
    ReasoningEffort.Medium -> tr("均衡 · Medium", "Medium")
    ReasoningEffort.High -> tr("深度 · High", "High")
    ReasoningEffort.XHigh -> tr("超深 · Extra High", "Extra High")
    ReasoningEffort.Max -> tr("极限 · Max", "Max")
    ReasoningEffort.Ultra -> tr("极致 · Ultra", "Ultra")
    ReasoningEffort.Persistent -> tr("∞ 持久推理", "Persistent")
}

private fun formatShortK(tokens: Long): String = when {
    tokens >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> "${tokens / 1_000L}k"
    else -> tokens.toString()
}
