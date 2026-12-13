package app.codex.ui.effects

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Wideband linear-motor haptics choreographer for Codex for Android.
 *
 * Uses Android 16/17 (API 36+) PWLE continuous envelope builders (`BasicEnvelopeBuilder` &
 * `WaveformEnvelopeBuilder`) when supported by hardware, API 30+ `VibrationEffect.Composition`
 * primitives on modern flagships, and graceful Compose [HapticFeedbackType] fallback on API 26-29.
 */
class CodexHaptics(
    context: Context,
    private val composeHaptic: HapticFeedback,
) {
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private val supportsEnvelopes: Boolean = Build.VERSION.SDK_INT >= 36 && runCatching {
        vibrator?.areEnvelopeEffectsSupported() == true
    }.getOrDefault(false)

    @Volatile
    private var lastLoupeTickMs: Long = 0L

    /** Stepped reasoning slider detent: amplitude scales subtly from Instant (0) to Ultra (6). */
    fun sliderTick(tierIndex: Int) {
        val scale = (0.35f + tierIndex.coerceIn(0, 6) * 0.10f).coerceIn(0.35f, 0.98f)
        if (!vibratePrimitives(VibrationEffect.Composition.PRIMITIVE_TICK to (scale to 0))) {
            composeHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    /** Turbo smooth lock-in when enabling Persistent (infinity) mode. */
    fun persistentLock() {
        if (supportsEnvelopes && Build.VERSION.SDK_INT >= 36) {
            val ok = runCatching {
                val effect = VibrationEffect.BasicEnvelopeBuilder()
                    .setInitialSharpness(0.2f)
                    .addControlPoint(0.75f, 0.85f, 80L)
                    .addControlPoint(0.0f, 0.3f, 40L)
                    .build()
                vibrateEffect(effect)
            }.isSuccess
            if (ok) return
        }
        if (!vibratePrimitives(
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK to (0.5f to 0),
                VibrationEffect.Composition.PRIMITIVE_CLICK to (0.85f to 60),
            )
        ) {
            composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    /** Precision snap-lock when swiping a Diff Hunk (Stage / Revert) or Queue Steer past threshold. */
    fun swipeDetent(activated: Boolean) {
        val ok = if (activated) {
            vibratePrimitives(VibrationEffect.Composition.PRIMITIVE_CLICK to (0.85f to 0))
        } else {
            vibratePrimitives(VibrationEffect.Composition.PRIMITIVE_LOW_TICK to (0.4f to 0))
        }
        if (!ok) {
            composeHaptic.performHapticFeedback(
                if (activated) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove,
            )
        }
    }

    /** Crisp double-tick confirmation for Approval Allow. */
    fun approveConfirm() {
        if (!vibratePrimitives(
                VibrationEffect.Composition.PRIMITIVE_CLICK to (0.70f to 0),
                VibrationEffect.Composition.PRIMITIVE_TICK to (0.95f to 75),
            )
        ) {
            composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    /** Low-sharpness dull double pulse for Approval Decline / Reject. */
    fun declineReject() {
        if (supportsEnvelopes && Build.VERSION.SDK_INT >= 36) {
            val ok = runCatching {
                val effect = VibrationEffect.BasicEnvelopeBuilder()
                    .setInitialSharpness(0.15f)
                    .addControlPoint(0.65f, 0.15f, 55L)
                    .addControlPoint(0.15f, 0.15f, 30L)
                    .addControlPoint(0.55f, 0.15f, 35L)
                    .addControlPoint(0.0f, 0.15f, 25L)
                    .build()
                vibrateEffect(effect)
            }.isSuccess
            if (ok) return
        }
        if (!vibratePrimitives(
                VibrationEffect.Composition.PRIMITIVE_THUD to (0.75f to 0),
                VibrationEffect.Composition.PRIMITIVE_THUD to (0.60f to 80),
            )
        ) {
            composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    /** Gentle 3-pulse wake-up tap when a background turn blocks on user approval. */
    fun needsInputAlert() {
        if (!vibratePrimitives(
                VibrationEffect.Composition.PRIMITIVE_CLICK to (0.90f to 0),
                VibrationEffect.Composition.PRIMITIVE_CLICK to (0.90f to 110),
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK to (0.50f to 110),
            )
        ) {
            composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    /** 40ms-throttled micro-snap while hovering DOM nodes with the Browser Annotate 2x Loupe. */
    fun loupeSnap() {
        val now = System.currentTimeMillis()
        if (now - lastLoupeTickMs < 40L) return
        lastLoupeTickMs = now
        if (!vibratePrimitives(VibrationEffect.Composition.PRIMITIVE_LOW_TICK to (0.30f to 0))) {
            composeHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    /** Firm frequency-sweep brake for Turn Interrupt / Abort. */
    fun emergencyAbort() {
        if (supportsEnvelopes && Build.VERSION.SDK_INT >= 36) {
            val ok = runCatching {
                val effect = VibrationEffect.WaveformEnvelopeBuilder()
                    .setInitialFrequencyHz(60f)
                    .addControlPoint(0.95f, 140f, 50L)
                    .addControlPoint(0.55f, 80f, 40L)
                    .addControlPoint(0.0f, 50f, 30L)
                    .build()
                vibrateEffect(effect)
            }.isSuccess
            if (ok) return
        }
        if (!vibratePrimitives(
                VibrationEffect.Composition.PRIMITIVE_CLICK to (1.0f to 0),
                VibrationEffect.Composition.PRIMITIVE_CLICK to (1.0f to 65),
            )
        ) {
            composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    @SuppressLint("MissingPermission")
    private fun vibratePrimitives(vararg steps: Pair<Int, Pair<Float, Int>>): Boolean {
        val v = vibrator ?: return false
        if (!v.hasVibrator() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return runCatching {
            val comp = VibrationEffect.startComposition()
            for ((primitive, params) in steps) {
                if (v.areAllPrimitivesSupported(primitive)) {
                    comp.addPrimitive(primitive, params.first.coerceIn(0.05f, 1f), params.second)
                } else {
                    return false
                }
            }
            v.vibrate(comp.compose())
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    private fun vibrateEffect(effect: VibrationEffect) {
        vibrator?.takeIf { it.hasVibrator() }?.vibrate(effect)
    }
}

@Composable
fun rememberCodexHaptics(): CodexHaptics {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    return remember(context, haptic) { CodexHaptics(context.applicationContext, haptic) }
}
