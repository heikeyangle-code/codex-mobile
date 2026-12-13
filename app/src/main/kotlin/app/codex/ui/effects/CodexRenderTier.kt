package app.codex.ui.effects

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.codex.ui.theme.CodexThemeStore

/**
 * Runtime optical & motion capability tiers.
 * Automatically degrades from flagship liquid glass (Tier S) to zero-blur opaque charcoal (Tier C)
 * on older APIs, low-RAM devices, power-save mode, thermal throttling, or user Reduce Blur preference.
 */
enum class CodexRenderTier {
    /** API 36+ flagship: full Haze 2.2 liquid glass, AGSL rim/shimmer, wideband PWLE haptics. */
    TierS,
    /** API 33-35 modern high-refresh: AGSL single-pass rim/shimmer + balanced glass blur. */
    TierA,
    /** API 31-32 standard hardware RenderEffect blur + drawWithCache fallback shimmer. */
    TierB,
    /** API 26-30, Reduce Blur, opaque theme preset, thermal throttle, or low-RAM: crisp opaque surfaces. */
    TierC,
}

@Immutable
data class CodexVisualCapabilities(
    val tier: CodexRenderTier,
    val blurEnabled: Boolean,
    val agslEnabled: Boolean,
    val motionReduced: Boolean,
    val shimmerActive: Boolean,
    val scrimAlpha: Float,
)

@Composable
fun rememberCodexVisualCapabilities(): CodexVisualCapabilities {
    val context = LocalContext.current
    val reduceBlurPref = CodexThemeStore.reduceBlurState
    val reduceMotionPref = CodexThemeStore.reduceMotionState
    val shimmerPref = CodexThemeStore.shimmerEnabledState
    val presetOpaque = CodexThemeStore.currentPresetState.opaqueWindows

    return remember(context, reduceBlurPref, reduceMotionPref, shimmerPref, presetOpaque) {
        probeVisualCapabilities(
            context = context,
            reduceBlurPref = reduceBlurPref,
            reduceMotionPref = reduceMotionPref,
            shimmerPref = shimmerPref,
            presetOpaque = presetOpaque,
        )
    }
}

fun probeVisualCapabilities(
    context: Context,
    reduceBlurPref: Boolean,
    reduceMotionPref: Boolean,
    shimmerPref: Boolean,
    presetOpaque: Boolean,
): CodexVisualCapabilities {
    val sdk = Build.VERSION.SDK_INT
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val lowRam = am?.isLowRamDevice == true
    val powerSave = pm?.isPowerSaveMode == true
    val thermalThrottled = if (sdk >= Build.VERSION_CODES.Q) {
        runCatching { pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }
            .getOrDefault(PowerManager.THERMAL_STATUS_NONE) >= PowerManager.THERMAL_STATUS_MODERATE
    } else {
        false
    }
    val systemAnimatorsOff = runCatching { !ValueAnimator.areAnimatorsEnabled() }.getOrDefault(false)
    val motionReduced = systemAnimatorsOff || reduceMotionPref
    val shimmerActive = !motionReduced && shimmerPref

    val forceOpaque = reduceBlurPref || presetOpaque || lowRam || powerSave || thermalThrottled
    val tier = when {
        forceOpaque || sdk < Build.VERSION_CODES.S -> CodexRenderTier.TierC
        sdk >= 36 -> CodexRenderTier.TierS
        sdk >= Build.VERSION_CODES.TIRAMISU -> CodexRenderTier.TierA
        else -> CodexRenderTier.TierB
    }

    val blurEnabled = tier != CodexRenderTier.TierC
    val agslEnabled = (tier == CodexRenderTier.TierS || tier == CodexRenderTier.TierA) &&
        sdk >= Build.VERSION_CODES.TIRAMISU
    val scrimAlpha = if (blurEnabled) 0.28f else 0.56f

    return CodexVisualCapabilities(
        tier = tier,
        blurEnabled = blurEnabled,
        agslEnabled = agslEnabled,
        motionReduced = motionReduced,
        shimmerActive = shimmerActive,
        scrimAlpha = scrimAlpha,
    )
}
