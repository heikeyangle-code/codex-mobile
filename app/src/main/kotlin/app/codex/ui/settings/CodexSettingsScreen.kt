package app.codex.ui.settings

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codex.BuildConfig
import app.codex.core.i18n.CodexLanguage
import app.codex.core.i18n.CodexLocale
import app.codex.core.i18n.tr
import app.codex.models.ChannelBRepository
import app.codex.protocol.Account
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexModelsController
import app.codex.ui.models.CodexSegmentedTrack
import app.codex.ui.models.FormBanner
import app.codex.ui.models.ModelsCard
import app.codex.ui.models.ModelsCardPadding
import app.codex.ui.models.ModelsDivider
import app.codex.ui.models.ModelsPageHorizontal
import app.codex.ui.models.ModelsSectionLabel
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.TagPill
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexColorMode
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.CodexThemePreset
import app.codex.ui.theme.CodexThemeStore
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.User
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X

/**
 * Codex Desktop-aligned Settings & Ecosystem Hub.
 *
 * Clean 3-tab structure:
 *  - General: Account & Models (Dual-Channel Models entry cleanly housed here),
 *    Language, Appearance & Optical Glass, and Voice Settings.
 *  - Ecosystem: MCP Servers (with resource/tool inspection), Skills (+ extra roots),
 *    Plugins & Marketplaces (search/install/detail/reconcile/add/upgrade), Apps, Hooks,
 *    and Experimental Features.
 *  - System: Dual-OS Runtime Environment (Ubuntu 24.04 4-Engine / Native Termux cleanly
 *    housed here), Remote Control Pairing & Clients, External Agent Config Import,
 *    Memory/Rollout/Diagnostics/Feedback, and atomic `~/.codex/config.toml` Editor.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodexSettingsScreen(
    capabilities: CodexVisualCapabilities,
    onOpenModels: () -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val ecoController = CodexEcosystemController.shared
    val eco by ecoController.state.collectAsStateWithLifecycle()
    val rtController = CodexRuntimeController.shared
    val rt by rtController.state.collectAsStateWithLifecycle()
    val session by CodexAppServerHost.shared.session.collectAsStateWithLifecycle()
    val modelsUi by CodexModelsController.shared.state.collectAsStateWithLifecycle()
    val customProviders by ChannelBRepository.providers.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }

    LaunchedEffect(session.ecosystemRefreshEpoch) {
        ecoController.refresh(ctx)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.bg)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(Lucide.ArrowLeft, tr("返回", "Back"), tint = p.ink, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("设置", "Settings"), style = MaterialTheme.typography.titleMedium, color = p.ink)
                Text(
                    text = "Codex ${BuildConfig.VERSION_NAME} · ${BuildConfig.UPSTREAM_CODEX_TAG} · ${capabilities.tier.name}",
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                )
            }
            IconButton(onClick = { ecoController.refresh(ctx) }, modifier = Modifier.size(36.dp)) {
                Icon(Lucide.RefreshCw, tr("刷新", "Refresh"), tint = p.inkSecondary, modifier = Modifier.size(16.dp))
            }
        }

        // 3-tab segmented switcher
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ModelsPageHorizontal, vertical = 4.dp),
        ) {
            CodexSegmentedTrack(
                options = listOf(
                    tr("通用", "General"),
                    tr("生态", "Ecosystem"),
                    tr("系统与环境", "System"),
                ),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
            )
        }

        if (eco.loading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = p.accent,
                trackColor = p.surfaceWell,
            )
        }

        val banner = eco.errorMessage ?: eco.statusMessage
        if (!banner.isNullOrBlank()) {
            val isErr = eco.errorMessage != null
            FormBanner(
                text = banner,
                tone = if (isErr) p.danger else p.success,
                icon = if (isErr) Lucide.X else Lucide.Check,
                onDismiss = { ecoController.clearBanner() },
                modifier = Modifier.padding(horizontal = ModelsPageHorizontal, vertical = 6.dp),
            )
        }

        when (selectedTab) {
            0 -> GeneralSettingsTab(
                account = session.account ?: modelsUi.account,
                activeModelId = session.activeModel?.takeIf { it.isNotBlank() } ?: modelsUi.activeModelId,
                activeProviderId = session.activeModelProvider?.takeIf { it.isNotBlank() } ?: modelsUi.activeProviderId,
                customProviderCount = customProviders.size,
                eco = eco,
                ecoController = ecoController,
                onOpenModels = onOpenModels,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            1 -> CodexSettingsEcosystemTab(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            else -> CodexSettingsSystemTab(
                eco = eco,
                ecoController = ecoController,
                rt = rt,
                rtController = rtController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneralSettingsTab(
    account: Account?,
    activeModelId: String,
    activeProviderId: String,
    customProviderCount: Int,
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    onOpenModels: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Account & Models Entry Card (Dual-Channel Models cleanly housed inside Settings)
        item(key = "gen_account_models_hdr") {
            ModelsSectionLabel(tr("账号与模型", "Account & Models"))
        }
        item(key = "gen_account_models_card") {
            ModelsCard(onClick = onOpenModels, accent = true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(ModelsCardPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(p.accentSoft)
                            .border(0.5.dp, p.accent.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (account != null) Lucide.User else Lucide.Cpu,
                            contentDescription = null,
                            tint = p.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = when (account) {
                                is Account.Chatgpt -> account.email.orEmpty().ifBlank { "ChatGPT ${account.planType.orEmpty()}" }
                                is Account.ApiKey -> tr("OpenAI API Key 已连接", "OpenAI API Key")
                                is Account.AmazonBedrock -> "Amazon Bedrock"
                                Account.Gcp -> "Google Cloud"
                                null -> tr("管理账号、配额与模型供应商", "Manage Account, Quotas & Providers")
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val detail = buildList {
                            if (activeModelId.isNotBlank()) add(activeModelId)
                            if (activeProviderId.isNotBlank()) add(activeProviderId)
                            if (customProviderCount > 0) {
                                add(tr("$customProviderCount 扩展供应商", "$customProviderCount custom"))
                            }
                        }.joinToString(" · ").ifBlank {
                            tr("ChatGPT OAuth、API Key 与扩展供应商网关", "ChatGPT OAuth, API Key & Custom Providers")
                        }
                        Text(
                            text = detail,
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TagPill(tr("管理", "Manage"), tone = p.accent)
                    Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                }
            }
        }

        // 2. Language (Zero-restart Bilingual EN / ZH-CN)
        item(key = "gen_lang_hdr") {
            ModelsSectionLabel(tr("界面语言", "Language"))
        }
        item(key = "gen_lang_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.Globe, null, tint = p.accent, modifier = Modifier.size(15.dp))
                        Text(
                            text = tr("零重启即时切换双语界面", "Instant zero-restart bilingual switch"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkSecondary,
                        )
                    }
                    val cur = CodexLocale.currentLanguageState
                    CodexSegmentedTrack(
                        options = listOf(
                            tr("跟随系统", "System"),
                            "English",
                            "简体中文", // i18n-ok
                        ),
                        selectedIndex = when (cur) {
                            CodexLanguage.System -> 0
                            CodexLanguage.English -> 1
                            CodexLanguage.SimplifiedChinese -> 2
                        },
                        onSelect = { idx ->
                            val target = when (idx) {
                                0 -> CodexLanguage.System
                                1 -> CodexLanguage.English
                                else -> CodexLanguage.SimplifiedChinese
                            }
                            CodexLocale.setLanguage(target)
                        },
                    )
                }
            }
        }

        // 3. Appearance, 15 Presets & Optical Accessibility
        item(key = "gen_appearance_hdr") {
            ModelsSectionLabel(tr("外观、液态玻璃与无障碍", "Appearance & Optical Glass"))
        }
        item(key = "gen_appearance_card") {
            ModelsCard {
                Column {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Palette, null, tint = p.accent, modifier = Modifier.size(15.dp))
                            Text(
                                text = tr("配色模式", "Color Mode"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = p.ink,
                            )
                        }
                        CodexSegmentedTrack(
                            options = listOf(
                                tr("跟随系统", "System"),
                                tr("深色炭黑", "Dark"),
                                tr("浅色", "Light"),
                            ),
                            selectedIndex = when (CodexThemeStore.currentColorModeState) {
                                CodexColorMode.System -> 0
                                CodexColorMode.Dark -> 1
                                CodexColorMode.Light -> 2
                            },
                            onSelect = { idx ->
                                CodexThemeStore.setColorMode(
                                    when (idx) {
                                        0 -> CodexColorMode.System
                                        1 -> CodexColorMode.Dark
                                        else -> CodexColorMode.Light
                                    },
                                )
                            },
                        )

                        Text(
                            text = tr("官方主题预设（自动同步 [tui] theme）", "Official Presets (Auto-sync [tui] theme)"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CodexThemePreset.entries.forEach { preset ->
                                val selected = CodexThemeStore.currentPresetState == preset
                                Row(
                                    modifier = Modifier
                                        .clip(codexSquircle(CodexRadii.Pill))
                                        .background(if (selected) p.accentSoft else p.surfaceWell)
                                        .border(0.5.dp, if (selected) p.accent else p.border, codexSquircle(CodexRadii.Pill))
                                        .clickable {
                                            CodexThemeStore.setPreset(preset)
                                            ecoController.syncThemePresetToConfig(ctx, preset)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (p.isDark) preset.accentDark else preset.accentLight))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = preset.displayName,
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                        color = if (selected) p.accent else p.ink,
                                    )
                                }
                            }
                        }
                    }

                    ModelsDivider()
                    ModelsToggleRow(
                        title = tr("AMOLED 纯黑底层 (#000000)", "AMOLED Pure Black (#000000)"),
                        supporting = tr("将深色模式画布压至纯黑以节省屏幕功耗", "Pitch-black L0/L1 canvas in dark mode"),
                        checked = CodexThemeStore.amoledPureBlackState,
                        onCheckedChange = { CodexThemeStore.setAmoledPureBlack(it) },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("减少模糊效果（实色炭灰）", "Reduce Blur Effects (Opaque Charcoal)"),
                        supporting = tr("关闭实时液态玻璃采样，切换至零功耗实色表面", "Switch liquid glass surfaces to crisp opaque charcoal"),
                        checked = CodexThemeStore.reduceBlurState,
                        onCheckedChange = { CodexThemeStore.setReduceBlur(it) },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("减弱动态效果", "Reduce Motion"),
                        supporting = tr("禁用空间弹跳动画，始终保留清晰任务进度标识", "Disable spatial springs while preserving progress cues"),
                        checked = CodexThemeStore.reduceMotionState,
                        onCheckedChange = { CodexThemeStore.setReduceMotion(it) },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("思考状态 112° 扫光特效", "Thinking 112° Text Shimmer"),
                        supporting = tr("可在关闭装饰扫光的同时保留实时思考摘要", "Disable decorative shimmer without hiding live thinking"),
                        checked = CodexThemeStore.shimmerEnabledState,
                        onCheckedChange = { CodexThemeStore.setShimmerEnabled(it) },
                    )
                }
            }
        }

        // 4. Voice Settings (`account/voiceSettings/read|write`)
        eco.voiceSettings?.takeIf { it.voices.isNotEmpty() || !it.voice.isNullOrBlank() }?.let { vs ->
            item(key = "gen_voice_hdr") {
                ModelsSectionLabel(tr("实时语音音色", "Realtime Voice"))
            }
            item(key = "gen_voice_card") {
                ModelsCard {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Volume2, null, tint = p.accent, modifier = Modifier.size(15.dp))
                            Text(
                                text = tr(
                                    "当前默认音色：${vs.selected.ifBlank { vs.voice ?: "—" }}",
                                    "Default voice: ${vs.selected.ifBlank { vs.voice ?: "—" }}",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkSecondary,
                            )
                        }
                        if (vs.voices.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                vs.voices.forEach { opt ->
                                    CodexChip(
                                        text = opt.displayName,
                                        selected = opt.voice == vs.selected,
                                        onClick = { ecoController.selectVoice(opt.voice) },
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
