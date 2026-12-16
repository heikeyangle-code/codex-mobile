package app.codex.ui.runtime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.runtime.RuntimeProvisioner
import app.codex.core.runtime.termux.GuestSystem
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Wrench
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay

/**
 * Coherent, flicker-free launch transition & runtime provisioning surface.
 *
 * Driven strictly by [CodexBootOverlayPolicy]:
 *  - Normal cold launches on an already-installed system show ZERO blocking overlay.
 *  - Fast-path verification (< 450ms) and fast engine connect (< 650ms) show ZERO banner.
 *  - Only slow warmups, engine disconnects, or minimized installs show the restrained
 *    non-blocking top status capsule.
 *  - Only first-launch system choice, heavy provisioning, or errors present the centered card.
 */
@Composable
fun CodexRuntimeSetupOverlay(
    state: CodexRuntimeController.RuntimeUiState,
    hostStatus: CodexAppServerHost.HostStatus = CodexAppServerHost.HostStatus.Stopped,
    @Suppress("UNUSED_PARAMETER") hazeState: HazeState? = null,
    @Suppress("UNUSED_PARAMETER") capabilities: CodexVisualCapabilities? = null,
    onSelectInitialSystem: (GuestSystem) -> Unit,
    onRetry: () -> Unit,
    onRepair: () -> Unit = {},
    onFallbackToSystem: (GuestSystem) -> Unit,
    onReconnectEngine: () -> Unit = {},
    onMinimize: () -> Unit,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Elapsed timers gated strictly on non-fast states so normal boots allocate zero timers.
    var bootElapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.phase, state.bootStartedAtElapsedMs, state.showSetupOverlay) {
        if (state.phase == CodexRuntimeController.BootPhase.Booting && !state.showSetupOverlay) {
            val started = state.bootStartedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
            val already = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
            bootElapsedMs = already
            val remaining = CodexBootOverlayPolicy.FAST_PATH_BANNER_DELAY_MS - already
            if (remaining > 0L) {
                delay(remaining)
                bootElapsedMs = (SystemClock.elapsedRealtime() - started).coerceAtLeast(
                    CodexBootOverlayPolicy.FAST_PATH_BANNER_DELAY_MS,
                )
            }
        } else {
            bootElapsedMs = 0L
        }
    }

    var engineWarmupElapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.phase, hostStatus) {
        if (state.phase == CodexRuntimeController.BootPhase.Ready &&
            hostStatus is CodexAppServerHost.HostStatus.Starting
        ) {
            engineWarmupElapsedMs = 0L
            delay(CodexBootOverlayPolicy.ENGINE_WARMUP_BANNER_DELAY_MS)
            engineWarmupElapsedMs = CodexBootOverlayPolicy.ENGINE_WARMUP_BANNER_DELAY_MS
        } else {
            engineWarmupElapsedMs = 0L
        }
    }

    val surface = CodexBootOverlayPolicy.resolveSurface(
        phase = state.phase,
        showSetupOverlay = state.showSetupOverlay,
        overlayMinimized = state.overlayMinimized,
        justCompletedSetup = state.justCompletedSetup,
        hostStatus = hostStatus,
        bootElapsedMs = bootElapsedMs,
        engineWarmupElapsedMs = engineWarmupElapsedMs,
    )

    // 1. Centered blocking card (first-launch chooser, real provisioning/rebuild/repair, or error).
    AnimatedVisibility(
        visible = surface == CodexBootOverlayPolicy.OverlaySurface.BlockingModal,
        enter = fadeIn(tween(220, easing = FastOutSlowInEasing)) +
            scaleIn(initialScale = 0.97f, animationSpec = tween(240, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(200, easing = FastOutSlowInEasing)) +
            scaleOut(targetScale = 0.98f, animationSpec = tween(200, easing = FastOutSlowInEasing)),
    ) {
        BlockingSetupModal(
            state = state,
            onSelectInitialSystem = onSelectInitialSystem,
            onRetry = onRetry,
            onRepair = onRepair,
            onFallbackToSystem = onFallbackToSystem,
            onMinimize = onMinimize,
            onDismiss = onDismiss,
        )
    }

    // 2. Restrained non-blocking top capsule (minimized install, slow warmup, or reconnect prompt).
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = surface == CodexBootOverlayPolicy.OverlaySurface.InlineStatusBanner,
            enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { -it / 2 } +
                fadeIn(tween(220)),
            exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { -it / 2 } +
                fadeOut(tween(180)),
        ) {
            InlineRuntimeCapsule(
                state = state,
                hostStatus = hostStatus,
                onExpand = onExpand,
                onReconnectEngine = onReconnectEngine,
            )
        }
    }
}

@Composable
private fun BlockingSetupModal(
    state: CodexRuntimeController.RuntimeUiState,
    onSelectInitialSystem: (GuestSystem) -> Unit,
    onRetry: () -> Unit,
    onRepair: () -> Unit,
    onFallbackToSystem: (GuestSystem) -> Unit,
    onMinimize: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val blockerInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(p.scrim.copy(alpha = 0.62f))
            .clickable(interactionSource = blockerInteraction, indication = null, onClick = {})
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 18.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(28.dp),
            color = p.surface,
            tonalElevation = 2.dp,
            shadowElevation = 18.dp,
            border = BorderStroke(1.dp, p.borderLight),
        ) {
            val contentKey = when (state.phase) {
                CodexRuntimeController.BootPhase.AwaitingSystemChoice -> "choice"
                CodexRuntimeController.BootPhase.Error -> "error"
                else -> "progress"
            }
            AnimatedContent(
                targetState = contentKey,
                transitionSpec = {
                    fadeIn(tween(200, easing = FastOutSlowInEasing)) togetherWith
                        fadeOut(tween(160, easing = FastOutSlowInEasing))
                },
                label = "RuntimeSetupModalStage",
            ) { stage ->
                when (stage) {
                    "choice" -> SystemChooserContent(
                        state = state,
                        onSelect = onSelectInitialSystem,
                    )

                    "error" -> ErrorRecoveryContent(
                        state = state,
                        onRetry = onRetry,
                        onRepair = onRepair,
                        onFallbackToSystem = onFallbackToSystem,
                    )

                    else -> ProvisioningProgressContent(
                        state = state,
                        onMinimize = onMinimize,
                        onDismiss = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun SystemChooserContent(
    state: CodexRuntimeController.RuntimeUiState,
    onSelect: (GuestSystem) -> Unit,
) {
    val p = LocalCodexPalette.current
    var selected by remember { mutableStateOf(GuestSystem.Ubuntu) }
    val termuxSupported = state.termuxCapability.supported

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 26.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.accentSoft)
                    .border(1.dp, p.accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.Terminal, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = tr("选择本地运行环境", "Choose Local Runtime"),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                )
                Text(
                    text = tr("两套系统目录与数据完全独立，随时可无损切换", "Both environments are strictly isolated and switchable anytime"),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkSecondary,
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        SystemChoiceOptionCard(
            title = tr("Ubuntu 24.04 容器", "Ubuntu 24.04 Container"),
            badge = tr("推荐 · 离线内置", "Recommended · Offline"),
            description = tr(
                "完整 GNU/Linux 工具链（git / rg / fd / Node / Python），支持 TAWCROOT / PRoot / Chroot 四引擎，开箱即用。",
                "Full GNU/Linux toolchain (git / rg / fd / Node / Python) with TAWCROOT / PRoot / Chroot engines, ready offline.",
            ),
            icon = Lucide.Cpu,
            selected = selected == GuestSystem.Ubuntu,
            enabled = true,
            onClick = { selected = GuestSystem.Ubuntu },
        )

        Spacer(Modifier.height(12.dp))

        SystemChoiceOptionCard(
            title = tr("原生 Termux (Bionic)", "Native Termux (Bionic)"),
            badge = if (termuxSupported) {
                tr("零虚拟化 · 原生性能", "Zero Virtualization · Native")
            } else {
                tr("当前构建不支持", "Unsupported on this build")
            },
            description = if (termuxSupported) {
                tr(
                    "16 字节定长独立重定位至 app.cdx/files/tx，原生运行 aarch64 Codex，与 Ubuntu 彻底平级隔离。",
                    "16-byte relocated in app.cdx/files/tx, running native aarch64 Codex completely isolated from Ubuntu.",
                )
            } else {
                state.termuxCapability.reason
                    ?: tr("需 sideload28 (targetSdk 28) 及 arm64-v8a 设备。", "Requires sideload28 (targetSdk 28) on arm64-v8a.")
            },
            icon = Lucide.Terminal,
            selected = selected == GuestSystem.Termux,
            enabled = termuxSupported,
            onClick = { if (termuxSupported) selected = GuestSystem.Termux },
        )

        Spacer(Modifier.height(22.dp))

        Button(
            onClick = { onSelect(selected) },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = p.accent,
                contentColor = p.onAccent,
            ),
        ) {
            Text(
                text = if (selected == GuestSystem.Ubuntu) {
                    tr("初始化 Ubuntu 24.04 环境", "Set up Ubuntu 24.04")
                } else {
                    tr("初始化原生 Termux 环境", "Set up Native Termux")
                },
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
            Spacer(Modifier.width(8.dp))
            Icon(Lucide.ArrowRight, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun SystemChoiceOptionCard(
    title: String,
    badge: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> p.borderLight.copy(alpha = 0.5f)
            selected -> p.accent
            else -> p.borderLight
        },
        animationSpec = tween(160),
        label = "ChoiceBorder",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            !enabled -> p.surfaceMuted.copy(alpha = 0.5f)
            selected -> p.accentSoft.copy(alpha = 0.65f)
            else -> p.surfaceMuted
        },
        animationSpec = tween(160),
        label = "ChoiceBg",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (!enabled) p.inkMuted else if (selected) p.accent else p.inkSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (enabled) p.ink else p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (selected) p.accent else Color.Transparent)
                    .border(
                        width = 1.5.dp,
                        color = if (selected) p.accent else p.border,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(Lucide.Check, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(12.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = badge,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = if (!enabled) p.inkMuted else p.accent,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = if (enabled) p.inkSecondary else p.inkMuted,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun ProvisioningProgressContent(
    state: CodexRuntimeController.RuntimeUiState,
    onMinimize: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val isReady = state.phase == CodexRuntimeController.BootPhase.Ready || state.justCompletedSetup
    val animatedProgress by animateFloatAsState(
        targetValue = if (isReady) 1f else state.progressFraction.coerceIn(0.03f, 0.99f),
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "SetupProgress",
    )
    val percent = (animatedProgress * 100f).toInt().coerceIn(0, 100)

    val heading = when {
        isReady -> tr("运行环境已就绪", "Runtime Ready")
        state.isSwitching -> tr(
            "正在切换至 ${if (state.activeSystem == GuestSystem.Ubuntu) "Ubuntu 24.04" else "Termux"}",
            "Switching to ${if (state.activeSystem == GuestSystem.Ubuntu) "Ubuntu 24.04" else "Termux"}",
        )
        state.installMode == RuntimeProvisioner.InstallMode.Rebuild -> tr("正在重建运行时", "Rebuilding Runtime")
        state.installMode == RuntimeProvisioner.InstallMode.Repair -> tr("正在无损修复运行时", "Repairing Runtime")
        else -> tr(
            "正在部署 ${if (state.activeSystem == GuestSystem.Ubuntu) "Ubuntu 24.04" else "Termux"}",
            "Setting up ${if (state.activeSystem == GuestSystem.Ubuntu) "Ubuntu 24.04" else "Termux"}",
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isReady) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(p.success.copy(alpha = 0.14f))
                            .border(1.5.dp, p.success, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.Check, contentDescription = null, tint = p.success, modifier = Modifier.size(22.dp))
                    }
                } else {
                    CircularProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.size(46.dp),
                        color = p.accent,
                        trackColor = p.borderLight,
                        strokeWidth = 3.dp,
                        strokeCap = StrokeCap.Round,
                    )
                    Icon(
                        imageVector = if (state.activeSystem == GuestSystem.Ubuntu) Lucide.Cpu else Lucide.Terminal,
                        contentDescription = null,
                        tint = p.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = heading,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = CodexBootOverlayPolicy.systemTag(state.activeSystem, state.activeEngine.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkSecondary,
                )
            }

            Text(
                text = "$percent%",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = if (isReady) p.success else p.accent,
            )
        }

        Spacer(Modifier.height(16.dp))

        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = if (isReady) p.success else p.accent,
            trackColor = p.surfaceMuted,
            strokeCap = StrokeCap.Round,
        )

        if (state.stepLabel.isNotBlank() || state.stepDetail.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = state.stepLabel,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = p.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.stepDetail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = state.stepDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (state.steps.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.surfaceMuted)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                state.steps.forEach { step ->
                    CompactStepRow(step)
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isReady) {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) {
                    Text(tr("进入 Codex", "Enter Codex"))
                }
            } else {
                TextButton(onClick = onMinimize) {
                    Text(
                        text = tr("转入后台继续", "Continue in background"),
                        color = p.inkSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactStepRow(step: CodexRuntimeController.SetupStepRecord) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(18.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (step.status) {
                CodexRuntimeController.StepStatus.Done -> {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(p.success.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.Check, contentDescription = null, tint = p.success, modifier = Modifier.size(10.dp))
                    }
                }

                CodexRuntimeController.StepStatus.Active -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = p.accent,
                        trackColor = p.borderLight,
                        strokeWidth = 2.dp,
                    )
                }

                CodexRuntimeController.StepStatus.Failed -> {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(p.danger),
                    )
                }

                CodexRuntimeController.StepStatus.Pending -> {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(p.border),
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = step.label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (step.status == CodexRuntimeController.StepStatus.Active) {
                    FontWeight.SemiBold
                } else {
                    FontWeight.Normal
                },
            ),
            color = when (step.status) {
                CodexRuntimeController.StepStatus.Active -> p.ink
                CodexRuntimeController.StepStatus.Done -> p.inkSecondary
                CodexRuntimeController.StepStatus.Failed -> p.danger
                CodexRuntimeController.StepStatus.Pending -> p.inkMuted
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ErrorRecoveryContent(
    state: CodexRuntimeController.RuntimeUiState,
    onRetry: () -> Unit,
    onRepair: () -> Unit,
    onFallbackToSystem: (GuestSystem) -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var showDetails by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val rawError = state.errorMessage?.takeIf { it.isNotBlank() }
        ?: tr("运行时初始化未完成，请重试或切换回已就绪的系统。", "Runtime setup did not finish. Retry or return to your ready system.")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.danger.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.ShieldAlert, contentDescription = null, tint = p.danger, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = tr("运行环境准备未完成", "Runtime Setup Interrupted"),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                )
                Text(
                    text = CodexBootOverlayPolicy.systemTag(state.activeSystem, state.activeEngine.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkSecondary,
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = rawError.lineSequence().firstOrNull().orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = p.ink,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(p.surfaceMuted)
                .clickable { showDetails = !showDetails }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr("诊断详情", "Diagnostic details"),
                style = MaterialTheme.typography.labelMedium,
                color = p.inkSecondary,
            )
            Icon(
                imageVector = if (showDetails) Lucide.ChevronUp else Lucide.ChevronDown,
                contentDescription = null,
                tint = p.inkSecondary,
                modifier = Modifier.size(16.dp),
            )
        }

        AnimatedVisibility(visible = showDetails) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.codeBg)
                    .border(1.dp, p.borderLight, RoundedCornerShape(12.dp))
                    .padding(12.dp),
            ) {
                Text(
                    text = rawError,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    ),
                    color = p.inkSecondary,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("codex-runtime-error", rawError))
                        copied = true
                    },
                ) {
                    Icon(Lucide.Copy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (copied) tr("已复制", "Copied") else tr("复制诊断信息", "Copy diagnostics"))
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        val fallback = state.fallbackOption
        if (fallback != null) {
            val fallbackName = if (fallback.system == GuestSystem.Ubuntu) "Ubuntu 24.04" else "Termux"
            Button(
                onClick = { onFallbackToSystem(fallback.system) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) {
                Icon(Lucide.RotateCcw, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (fallback.isReturnFromSwitch) {
                        tr("返回原系统（$fallbackName）", "Return to $fallbackName")
                    } else {
                        tr("切换至 $fallbackName", "Switch to $fallbackName")
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, p.border),
            ) {
                Icon(Lucide.RefreshCw, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("重试", "Retry"), color = p.ink)
            }
            OutlinedButton(
                onClick = onRepair,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, p.border),
            ) {
                Icon(Lucide.Wrench, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("无损修复", "Repair"), color = p.ink)
            }
        }
    }
}

@Composable
private fun InlineRuntimeCapsule(
    state: CodexRuntimeController.RuntimeUiState,
    hostStatus: CodexAppServerHost.HostStatus,
    onExpand: () -> Unit,
    onReconnectEngine: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val isSetupMinimized = state.showSetupOverlay && state.overlayMinimized
    val isHostFailed = state.phase == CodexRuntimeController.BootPhase.Ready &&
        hostStatus is CodexAppServerHost.HostStatus.Failed
    val isHostStarting = state.phase == CodexRuntimeController.BootPhase.Ready &&
        hostStatus is CodexAppServerHost.HostStatus.Starting

    val label = when {
        isHostFailed -> tr("Codex 引擎连接已中断", "Codex engine disconnected")
        isHostStarting -> (hostStatus as CodexAppServerHost.HostStatus.Starting).detail.ifBlank {
            tr("正在连接本地 Codex 引擎…", "Connecting to local Codex engine…")
        }
        state.justCompletedSetup -> tr("运行环境已就绪", "Runtime ready")
        else -> state.stepLabel.ifBlank { tr("正在准备运行环境…", "Preparing runtime…") }
    }

    val clickableModifier = when {
        isSetupMinimized -> Modifier.clickable(onClick = onExpand)
        isHostFailed -> Modifier.clickable(onClick = onReconnectEngine)
        else -> Modifier
    }

    Surface(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .clip(RoundedCornerShape(999.dp))
            .then(clickableModifier),
        shape = RoundedCornerShape(999.dp),
        color = p.surfaceElevated,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(
            width = 1.dp,
            color = if (isHostFailed) p.danger.copy(alpha = 0.4f) else p.borderLight,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                isHostFailed -> {
                    Icon(Lucide.ShieldAlert, contentDescription = null, tint = p.danger, modifier = Modifier.size(15.dp))
                }

                state.justCompletedSetup -> {
                    Icon(Lucide.Check, contentDescription = null, tint = p.success, modifier = Modifier.size(15.dp))
                }

                else -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = p.accent,
                        trackColor = p.borderLight,
                        strokeWidth = 2.dp,
                    )
                }
            }
            Spacer(Modifier.width(9.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isHostFailed) {
                Spacer(Modifier.width(10.dp))
                Text(
                    text = tr("重连", "Reconnect"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.accent,
                )
            } else if (isSetupMinimized && !state.justCompletedSetup) {
                val pct = (state.progressFraction * 100f).toInt().coerceIn(0, 99)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = p.accent,
                )
            }
        }
    }
}
