package app.codex.ui.runtime

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.runtime.RuntimeProvisioner
import app.codex.core.runtime.termux.GuestSystem
import app.codex.ui.effects.CodexLogoMark
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.effects.rememberCodexHaptics
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.X
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * Dedicated, custom-drawn Dual-System Setup, Switch & Recovery Overlay.
 *
 * Mounted at root level in `CodexAppRoot` so first-launch selection, system switches from
 * Settings, and non-destructive repairs all present a unified, high-craft Codex Desktop
 * choreography with zero Material stock dialogs.
 */
@Composable
fun CodexRuntimeSetupOverlay(
    state: CodexRuntimeController.RuntimeUiState,
    hazeState: HazeState?,
    capabilities: CodexVisualCapabilities,
    onSelectInitialSystem: (GuestSystem) -> Unit,
    onRetry: () -> Unit,
    onFallbackToSystem: (GuestSystem) -> Unit,
    onMinimize: () -> Unit,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val haptics = rememberCodexHaptics()

    val showFullOverlay = state.showSetupOverlay && !state.overlayMinimized
    val showMinimizedPill = state.showSetupOverlay &&
        state.overlayMinimized &&
        state.phase == CodexRuntimeController.BootPhase.Booting

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Compact Floating Progress Pill when minimized during background provisioning
        AnimatedVisibility(
            visible = showMinimizedPill,
            enter = slideInVertically(
                initialOffsetY = { -it },
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.82f),
            ) + fadeIn(tween(180)),
            exit = slideOutVertically(
                targetOffsetY = { -it },
                animationSpec = tween(180),
            ) + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 10.dp, start = 16.dp, end = 16.dp),
        ) {
            MinimizedRuntimePill(
                state = state,
                onClick = {
                    haptics.loupeSnap()
                    onExpand()
                },
            )
        }

        // 2. Full Custom-Drawn Setup / Switch / Recovery Modal Surface
        AnimatedVisibility(
            visible = showFullOverlay,
            enter = fadeIn(tween(220, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(200, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            val backdropMod = if (hazeState != null && capabilities.blurEnabled) {
                Modifier
                    .fillMaxSize()
                    .hazeEffect(
                        state = hazeState,
                        style = HazeStyle(
                            backgroundColor = p.bgUnder,
                            tint = HazeTint(p.scrim.copy(alpha = if (p.isDark) 0.72f else 0.56f)),
                            blurRadius = 22.dp,
                            noiseFactor = 0.03f,
                        ),
                    )
            } else {
                Modifier
                    .fillMaxSize()
                    .background(p.scrim.copy(alpha = if (p.isDark) 0.78f else 0.62f))
            }

            Box(
                modifier = backdropMod
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { /* consume touches behind modal */ },
                    )
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                val cardShape = codexSquircle(CodexRadii.Sheet)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp)
                        .clip(cardShape)
                        .background(p.surface)
                        .border(0.75.dp, p.borderStrong.copy(alpha = 0.7f), cardShape)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AnimatedContent(
                        targetState = state.phase,
                        transitionSpec = {
                            (fadeIn(tween(240)) + scaleIn(
                                initialScale = 0.96f,
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.86f),
                            )) togetherWith (fadeOut(tween(160)) + scaleOut(targetScale = 0.98f))
                        },
                        label = "RuntimeSetupPhase",
                    ) { phase ->
                        when (phase) {
                            CodexRuntimeController.BootPhase.AwaitingSystemChoice -> {
                                FirstLaunchChooserStage(
                                    state = state,
                                    onConfirm = { chosen ->
                                        haptics.approveConfirm()
                                        onSelectInitialSystem(chosen)
                                    },
                                )
                            }

                            CodexRuntimeController.BootPhase.Booting,
                            CodexRuntimeController.BootPhase.Ready,
                            CodexRuntimeController.BootPhase.Idle,
                            -> {
                                ProvisioningProgressStage(
                                    state = state,
                                    onMinimize = {
                                        haptics.loupeSnap()
                                        onMinimize()
                                    },
                                    onDismiss = {
                                        haptics.loupeSnap()
                                        onDismiss()
                                    },
                                )
                            }

                            CodexRuntimeController.BootPhase.Error -> {
                                ErrorRecoveryStage(
                                    state = state,
                                    onRetry = {
                                        haptics.approveConfirm()
                                        onRetry()
                                    },
                                    onFallback = { target ->
                                        haptics.approveConfirm()
                                        onFallbackToSystem(target)
                                    },
                                    onDismiss = {
                                        haptics.loupeSnap()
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

@Composable
private fun FirstLaunchChooserStage(
    state: CodexRuntimeController.RuntimeUiState,
    onConfirm: (GuestSystem) -> Unit,
) {
    val p = LocalCodexPalette.current
    val haptics = rememberCodexHaptics()
    var selected by remember { mutableStateOf(GuestSystem.Ubuntu) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedRuntimeEmblem(
            system = selected,
            phase = CodexRuntimeController.BootPhase.AwaitingSystemChoice,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = tr("选择你的运行环境", "Choose Your Runtime"),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = p.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = tr(
                "两套系统物理平级隔离，之后随时可在设置中无损切换。",
                "Both systems live in isolated sibling trees and can be switched anytime in Settings.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = p.inkSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(18.dp))

        SystemChoiceCard(
            title = "Ubuntu 24.04 LTS",
            badge = tr("推荐 · 离线内置", "Recommended · Offline"),
            badgeColor = p.accent,
            badgeBg = p.accentSoft,
            icon = Lucide.Layers,
            subtitle = tr(
                "完整 glibc Linux 生态与四级容器引擎（TAWCROOT v8 / Chroot / Proroot / PRoot），无需联网即可部署。",
                "Full glibc Linux userland with 4-engine container runtime. Ready offline immediately.",
            ),
            selected = selected == GuestSystem.Ubuntu,
            enabled = true,
            onClick = {
                haptics.loupeSnap()
                selected = GuestSystem.Ubuntu
            },
        )
        Spacer(Modifier.height(10.dp))
        val termuxSupported = state.termuxCapability.supported
        SystemChoiceCard(
            title = "Native Termux",
            badge = if (termuxSupported) {
                tr("100% 原生速度 · 在线", "100% Native · Online")
            } else {
                tr("需要 sideload28", "Requires sideload28")
            },
            badgeColor = if (termuxSupported) p.success else p.warning,
            badgeBg = if (termuxSupported) p.successSoft else p.warningSoft,
            icon = Lucide.Terminal,
            subtitle = if (termuxSupported) {
                tr(
                    "Android Bionic 零容器直跑，16 字节 ELF 原地重定位，首次需联网下载约 320 MB。",
                    "Zero-container Android Bionic execution with 16-byte ELF relocation (~320 MB online).",
                )
            } else {
                state.termuxCapability.reason ?: tr(
                    "当前安装包受 Android W^X 限制，请安装 sideload28 变体以启用原生 Termux。",
                    "Blocked by Android W^X on this targetSdk; install the sideload28 build for native Termux.",
                )
            },
            selected = selected == GuestSystem.Termux,
            enabled = termuxSupported,
            onClick = {
                if (termuxSupported) {
                    haptics.loupeSnap()
                    selected = GuestSystem.Termux
                }
            },
        )

        Spacer(Modifier.height(20.dp))
        PrimarySetupButton(
            text = if (selected == GuestSystem.Ubuntu) {
                tr("开始部署 Ubuntu 24.04", "Deploy Ubuntu 24.04")
            } else {
                tr("开始部署 Native Termux", "Deploy Native Termux")
            },
            icon = Lucide.ChevronRight,
            onClick = { onConfirm(selected) },
        )
    }
}

@Composable
private fun SystemChoiceCard(
    title: String,
    badge: String,
    badgeColor: Color,
    badgeBg: Color,
    icon: ImageVector,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Card)
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> p.borderLight
            selected -> p.accent
            else -> p.border
        },
        animationSpec = tween(200),
        label = "ChoiceBorder",
    )
    val borderWidth by animateDpAsState(
        targetValue = if (selected && enabled) 1.5.dp else 0.75.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "ChoiceBorderW",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected && enabled) p.accentSoft.copy(alpha = if (p.isDark) 0.22f else 0.45f) else p.surfaceWell,
        animationSpec = tween(200),
        label = "ChoiceBg",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.56f)
            .clip(shape)
            .background(bgColor)
            .border(borderWidth, borderColor, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(codexSquircle(CodexRadii.Button))
                    .background(if (selected && enabled) p.accent.copy(alpha = 0.16f) else p.surfaceRaised),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected && enabled) p.accent else p.inkSecondary,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = p.ink,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Pill))
                    .background(badgeBg)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = badgeColor,
                )
            }
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = p.inkSecondary,
            lineHeight = 17.sp,
        )
    }
}

@Composable
private fun ProvisioningProgressStage(
    state: CodexRuntimeController.RuntimeUiState,
    onMinimize: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val isReady = state.phase == CodexRuntimeController.BootPhase.Ready

    val animatedProgress by animateFloatAsState(
        targetValue = if (isReady) 1f else state.progressFraction.coerceIn(0.02f, 0.99f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "SetupProgress",
    )
    val percent = (animatedProgress * 100f).toInt().coerceIn(0, 100)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top header bar: system route pill + minimize button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SystemTransitionPill(
                committed = state.committedSystem,
                target = state.activeSystem,
                isSwitching = state.isSwitching,
                installMode = state.installMode,
            )
            if (!isReady) {
                Box(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Pill))
                        .background(p.surfaceWell)
                        .border(0.5.dp, p.border, codexSquircle(CodexRadii.Pill))
                        .clickable(onClick = onMinimize)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = tr("后台", "Minimize"),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = p.inkSecondary,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(p.surfaceWell)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.X, null, tint = p.inkSecondary, modifier = Modifier.size(14.dp))
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        AnimatedRuntimeEmblem(
            system = state.activeSystem,
            phase = state.phase,
        )

        Spacer(Modifier.height(14.dp))

        AnimatedContent(
            targetState = if (isReady) {
                tr("运行环境已就绪", "Runtime Ready")
            } else {
                state.stepLabel.ifBlank { tr("正在准备运行环境…", "Preparing runtime…") }
            },
            transitionSpec = {
                (fadeIn(tween(180)) + slideInVertically { it / 3 }) togetherWith
                    (fadeOut(tween(140)) + slideOutVertically { -it / 3 })
            },
            label = "SetupHeadline",
        ) { headline ->
            Text(
                text = headline,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = p.ink,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = state.stepDetail.ifBlank {
                if (state.activeSystem == GuestSystem.Ubuntu) {
                    "Ubuntu 24.04 · ${state.activeEngine.name}"
                } else {
                    "Native Termux · Bionic"
                }
            },
            style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
            color = p.inkMuted,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(16.dp))

        // Shimmering spring-interpolated progress track + tabular percentage
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ShimmerProgressTrack(
                progress = animatedProgress,
                accentColor = if (isReady) p.success else p.accent,
                trackColor = p.surfaceWell,
                isComplete = isReady,
                modifier = Modifier.weight(1f).height(6.dp),
            )
            Text(
                text = "$percent%",
                style = CodexTabularMonoStyle.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (isReady) p.success else p.ink,
            )
        }

        if (state.steps.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            StepTimelineCard(steps = state.steps)
        }
    }
}

@Composable
private fun ErrorRecoveryStage(
    state: CodexRuntimeController.RuntimeUiState,
    onRetry: () -> Unit,
    onFallback: (GuestSystem) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var showDetail by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedRuntimeEmblem(
            system = state.activeSystem,
            phase = CodexRuntimeController.BootPhase.Error,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = if (state.isSwitching) {
                tr(
                    "切换至 ${systemDisplayName(state.activeSystem)} 未能完成",
                    "Switch to ${systemDisplayName(state.activeSystem)} Failed",
                )
            } else {
                tr(
                    "${systemDisplayName(state.activeSystem)} 部署失败",
                    "${systemDisplayName(state.activeSystem)} Setup Failed",
                )
            },
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = p.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (state.isSwitching) {
                tr(
                    "原有 ${systemDisplayName(state.committedSystem)} 环境与数据完好无损，你可以重试或一键退回。",
                    "Your ${systemDisplayName(state.committedSystem)} environment is untouched. Retry or return safely.",
                )
            } else {
                tr(
                    "请检查网络或存储空间后重试，或切换至另一套独立运行环境。",
                    "Check network/storage and retry, or switch to the alternative isolated runtime.",
                )
            },
            style = MaterialTheme.typography.bodySmall,
            color = p.inkSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 18.sp,
        )

        val errMsg = state.errorMessage.orEmpty()
        if (errMsg.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            val boxShape = codexSquircle(CodexRadii.Panel)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(boxShape)
                    .background(p.dangerSoft.copy(alpha = if (p.isDark) 0.25f else 0.65f))
                    .border(0.75.dp, p.danger.copy(alpha = 0.4f), boxShape)
                    .clickable { showDetail = !showDetail }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Lucide.ShieldAlert, null, tint = p.danger, modifier = Modifier.size(14.dp))
                    Text(
                        text = tr("诊断信息", "Diagnostic Detail"),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = p.danger,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (showDetail) Lucide.ChevronDown else Lucide.ChevronRight,
                        contentDescription = null,
                        tint = p.danger,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = errMsg,
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                    color = p.ink,
                    maxLines = if (showDetail) 12 else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        val fallback = state.fallbackOption
        if (fallback != null) {
            PrimarySetupButton(
                text = if (fallback.isReturnFromSwitch) {
                    tr("一键退回 ${systemDisplayName(fallback.system)}", "Return to ${systemDisplayName(fallback.system)}")
                } else {
                    tr("改用 ${systemDisplayName(fallback.system)}", "Use ${systemDisplayName(fallback.system)}")
                },
                icon = Lucide.ShieldCheck,
                onClick = { onFallback(fallback.system) },
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SecondarySetupButton(
                    text = tr("重试", "Retry"),
                    icon = Lucide.RefreshCw,
                    modifier = Modifier.weight(1f),
                    onClick = onRetry,
                )
                SecondarySetupButton(
                    text = tr("关闭", "Dismiss"),
                    icon = Lucide.X,
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
            }
        } else {
            PrimarySetupButton(
                text = tr("重试部署", "Retry Setup"),
                icon = Lucide.RefreshCw,
                onClick = onRetry,
            )
            Spacer(Modifier.height(8.dp))
            SecondarySetupButton(
                text = tr("稍后处理", "Dismiss"),
                icon = Lucide.X,
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss,
            )
        }
    }
}

/**
 * Custom-drawn Canvas emblem with concentric orbital sweep, breathing halo, and completion ripple.
 */
@Composable
private fun AnimatedRuntimeEmblem(
    system: GuestSystem,
    phase: CodexRuntimeController.BootPhase,
) {
    val p = LocalCodexPalette.current
    val infinite = rememberInfiniteTransition(label = "RuntimeEmblem")
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "OrbitAngle",
    )
    val haloScale by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "HaloScale",
    )

    val ringColor by animateColorAsState(
        targetValue = when (phase) {
            CodexRuntimeController.BootPhase.Ready -> p.success
            CodexRuntimeController.BootPhase.Error -> p.danger
            else -> p.accent
        },
        animationSpec = tween(260),
        label = "RingColor",
    )

    val readyPop by animateFloatAsState(
        targetValue = if (phase == CodexRuntimeController.BootPhase.Ready) 1.06f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
        label = "ReadyPop",
    )

    Box(
        modifier = Modifier.size(84.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = readyPop
                    scaleY = readyPop
                },
        ) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Soft radial ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ringColor.copy(alpha = 0.22f), Color.Transparent),
                    center = center,
                    radius = radius * haloScale,
                ),
                radius = radius * haloScale,
                center = center,
            )

            val strokePx = 2.5.dp.toPx()
            val inset = 6.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)

            // Subtle hairline base track
            drawArc(
                color = ringColor.copy(alpha = 0.16f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx),
            )

            when (phase) {
                CodexRuntimeController.BootPhase.Booting -> {
                    rotate(degrees = orbitAngle, pivot = center) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.45f to ringColor.copy(alpha = 0.35f),
                                0.85f to ringColor,
                                1.0f to ringColor,
                                center = center,
                            ),
                            startAngle = 0f,
                            sweepAngle = 220f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }
                }
                CodexRuntimeController.BootPhase.Ready,
                CodexRuntimeController.BootPhase.Error,
                -> {
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
                else -> {
                    rotate(degrees = orbitAngle * 0.35f, pivot = center) {
                        drawArc(
                            color = ringColor.copy(alpha = 0.55f),
                            startAngle = 0f,
                            sweepAngle = 90f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }
                }
            }
        }

        // Inner squircle badge
        val innerShape = codexSquircle(18.dp)
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(innerShape)
                .background(p.surfaceRaised)
                .border(0.75.dp, p.borderStrong.copy(alpha = 0.65f), innerShape),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = phase,
                transitionSpec = {
                    (scaleIn(spring(dampingRatio = 0.65f)) + fadeIn(tween(180))) togetherWith fadeOut(tween(140))
                },
                label = "InnerGlyph",
            ) { currentPhase ->
                when (currentPhase) {
                    CodexRuntimeController.BootPhase.Ready -> {
                        Icon(Lucide.Check, null, tint = p.success, modifier = Modifier.size(26.dp))
                    }
                    CodexRuntimeController.BootPhase.Error -> {
                        Icon(Lucide.ShieldAlert, null, tint = p.danger, modifier = Modifier.size(24.dp))
                    }
                    else -> {
                        CodexLogoMark(size = 28.dp, tint = p.ink)
                    }
                }
            }
        }

        // Tiny system corner tag (Ubuntu vs Termux)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 6.dp, bottom = 6.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(p.surface)
                .border(1.dp, p.borderStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (system == GuestSystem.Termux) Lucide.Terminal else Lucide.Cpu,
                contentDescription = null,
                tint = ringColor,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

@Composable
private fun ShimmerProgressTrack(
    progress: Float,
    accentColor: Color,
    trackColor: Color,
    isComplete: Boolean,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "ProgressShimmer")
    val shimmerX by infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ShimmerX",
    )

    Canvas(modifier = modifier) {
        val r = size.height / 2f
        val corner = CornerRadius(r, r)
        drawRoundRect(color = trackColor, cornerRadius = corner, size = size)

        val fillW = (size.width * progress.coerceIn(0f, 1f)).coerceAtLeast(size.height)
        drawRoundRect(
            color = accentColor,
            cornerRadius = corner,
            size = Size(fillW, size.height),
        )

        if (!isComplete && fillW > size.height * 2f) {
            val bandCenter = fillW * shimmerX
            val bandHalf = fillW * 0.28f
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.34f), Color.Transparent),
                    startX = bandCenter - bandHalf,
                    endX = bandCenter + bandHalf,
                ),
                cornerRadius = corner,
                size = Size(fillW, size.height),
            )
        }
    }
}

@Composable
private fun StepTimelineCard(
    steps: List<CodexRuntimeController.SetupStepRecord>,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Card)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surfaceWell)
            .border(0.5.dp, p.borderLight, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        steps.forEachIndexed { idx, step ->
            val isLast = idx == steps.lastIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Node + connecting vertical hairline rail
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(18.dp),
                ) {
                    StepStatusDot(status = step.status)
                    if (!isLast) {
                        val railColor by animateColorAsState(
                            targetValue = if (step.status == CodexRuntimeController.StepStatus.Done) {
                                p.success.copy(alpha = 0.55f)
                            } else {
                                p.borderLight
                            },
                            animationSpec = tween(220),
                            label = "RailColor",
                        )
                        Box(
                            modifier = Modifier
                                .width(1.5.dp)
                                .weight(1f)
                                .padding(vertical = 3.dp)
                                .background(railColor),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = if (isLast) 0.dp else 10.dp),
                ) {
                    val labelColor by animateColorAsState(
                        targetValue = when (step.status) {
                            CodexRuntimeController.StepStatus.Active -> p.ink
                            CodexRuntimeController.StepStatus.Done -> p.inkSecondary
                            CodexRuntimeController.StepStatus.Failed -> p.danger
                            CodexRuntimeController.StepStatus.Pending -> p.inkMuted
                        },
                        animationSpec = tween(180),
                        label = "StepLabelColor",
                    )
                    Text(
                        text = step.label,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            fontWeight = if (step.status == CodexRuntimeController.StepStatus.Active) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Normal
                            },
                        ),
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AnimatedVisibility(
                        visible = step.status == CodexRuntimeController.StepStatus.Active && step.detail.isNotBlank(),
                        enter = expandVertically(tween(160)) + fadeIn(tween(160)),
                        exit = shrinkVertically(tween(140)) + fadeOut(tween(120)),
                    ) {
                        Text(
                            text = step.detail,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepStatusDot(status: CodexRuntimeController.StepStatus) {
    val p = LocalCodexPalette.current
    val infinite = rememberInfiniteTransition(label = "ActiveDotPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "DotPulse",
    )

    Box(
        modifier = Modifier.size(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            CodexRuntimeController.StepStatus.Done -> {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(p.successSoft)
                        .border(1.dp, p.success, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.Check, null, tint = p.success, modifier = Modifier.size(10.dp))
                }
            }

            CodexRuntimeController.StepStatus.Active -> {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(p.accent.copy(alpha = 0.18f * pulse))
                        .border(1.25.dp, p.accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(p.accent),
                    )
                }
            }

            CodexRuntimeController.StepStatus.Failed -> {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(p.dangerSoft)
                        .border(1.dp, p.danger, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.X, null, tint = p.danger, modifier = Modifier.size(10.dp))
                }
            }

            CodexRuntimeController.StepStatus.Pending -> {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .border(1.dp, p.borderStrong.copy(alpha = 0.5f), CircleShape),
                )
            }
        }
    }
}

@Composable
private fun SystemTransitionPill(
    committed: GuestSystem,
    target: GuestSystem,
    isSwitching: Boolean,
    installMode: RuntimeProvisioner.InstallMode?,
) {
    val p = LocalCodexPalette.current
    val pillShape = codexSquircle(CodexRadii.Pill)
    val text = when {
        isSwitching && committed != target -> "${systemShortName(committed)} → ${systemShortName(target)}"
        installMode == RuntimeProvisioner.InstallMode.Repair -> "${systemShortName(target)} · ${tr("无损修复", "Repair")}"
        installMode == RuntimeProvisioner.InstallMode.Rebuild -> "${systemShortName(target)} · ${tr("重建", "Rebuild")}"
        else -> systemDisplayName(target)
    }
    Row(
        modifier = Modifier
            .clip(pillShape)
            .background(p.surfaceWell)
            .border(0.5.dp, p.border, pillShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Lucide.HardDrive,
            contentDescription = null,
            tint = p.accent,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = text,
            style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
            color = p.inkSecondary,
        )
    }
}

@Composable
private fun MinimizedRuntimePill(
    state: CodexRuntimeController.RuntimeUiState,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val pct = (state.progressFraction * 100f).toInt().coerceIn(0, 99)
    val pillShape = codexSquircle(CodexRadii.Pill)

    Row(
        modifier = Modifier
            .clip(pillShape)
            .background(p.surfaceElevated)
            .border(0.75.dp, p.accent.copy(alpha = 0.55f), pillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (state.activeSystem == GuestSystem.Termux) Lucide.Terminal else Lucide.Cpu,
            contentDescription = null,
            tint = p.accent,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = state.stepLabel.ifBlank { tr("正在部署运行环境…", "Preparing runtime…") },
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 200.dp),
        )
        Text(
            text = "$pct%",
            style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = p.accent,
        )
    }
}

@Composable
private fun PrimarySetupButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Button)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(p.ctaBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = p.ctaInk,
        )
        Spacer(Modifier.width(8.dp))
        Icon(icon, null, tint = p.ctaInk, modifier = Modifier.size(15.dp))
    }
}

@Composable
private fun SecondarySetupButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Button)
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(shape)
            .background(p.surfaceWell)
            .border(0.75.dp, p.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = p.inkSecondary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = p.ink,
        )
    }
}

private fun systemDisplayName(system: GuestSystem): String = when (system) {
    GuestSystem.Ubuntu -> "Ubuntu 24.04"
    GuestSystem.Termux -> "Native Termux"
}

private fun systemShortName(system: GuestSystem): String = when (system) {
    GuestSystem.Ubuntu -> "Ubuntu"
    GuestSystem.Termux -> "Termux"
}
