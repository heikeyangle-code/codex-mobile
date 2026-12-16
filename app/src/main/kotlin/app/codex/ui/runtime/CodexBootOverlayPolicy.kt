package app.codex.ui.runtime

import app.codex.core.runtime.RuntimeProvisioner
import app.codex.core.runtime.termux.GuestSystem
import app.codex.runtime.CodexAppServerHost

/**
 * Pure, deterministic state-machine policy governing when the runtime launch overlay,
 * subtle non-blocking warmup capsule, or recovery sheet should be presented.
 *
 * Designed specifically to eliminate the "sudden unreadable animation flash seconds after
 * launch" defect:
 *  1. Normal cold launches on an already-installed system NEVER show a full-screen blocking
 *     modal — even if an incremental update or fast-path config warning runs.
 *  2. Fast-path checks completing under [FAST_PATH_BANNER_DELAY_MS] show zero chrome at all.
 *  3. Engine cold-start warmup stays completely invisible unless it exceeds
 *     [ENGINE_WARMUP_BANNER_DELAY_MS], at which point a restrained, non-blocking top capsule
 *     fades in and dismisses seamlessly on `Connected`.
 *  4. Genuine blocking setup (first-ever install, rebuild, repair, or switching to an
 *     uninstalled OS) enforces minimum-dwell hysteresis so completion transitions are calm
 *     and readable rather than flashing briefly.
 */
object CodexBootOverlayPolicy {

    /** Fast-path runtime verification under this threshold renders zero UI chrome. */
    const val FAST_PATH_BANNER_DELAY_MS: Long = 450L

    /** Local `codex app-server` startup under this threshold renders zero warmup capsule. */
    const val ENGINE_WARMUP_BANNER_DELAY_MS: Long = 650L

    /** Minimum time a blocking setup overlay stays visible once shown so it never flashes. */
    const val MIN_BLOCKING_DWELL_MS: Long = 750L

    /** Calm hold duration on the "Ready" completion check before smoothly gliding away. */
    const val COMPLETION_HOLD_MS: Long = 650L

    /** Upper bound on completion dwell so users are never delayed unnecessarily. */
    const val MAX_COMPLETION_DWELL_MS: Long = 1_000L

    enum class BootIntent {
        ColdFastPath,
        InitialChoice,
        FirstInstall,
        SystemSwitch,
        Repair,
        Rebuild,
    }

    enum class OverlaySurface {
        None,
        InlineStatusBanner,
        BlockingModal,
    }

    /**
     * Decide whether a boot operation should immediately show the full-screen blocking setup
     * modal at start.
     *
     * Key invariant: an already-installed [BootIntent.ColdFastPath] NEVER triggers a blocking
     * modal. Switching to an already-installed second OS also uses the calm non-blocking
     * inline banner instead of a disruptive full-screen takeover.
     */
    fun shouldShowBlockingAtStart(
        intent: BootIntent,
        targetAlreadyReady: Boolean,
        explicitOverlay: Boolean,
    ): Boolean = when (intent) {
        BootIntent.InitialChoice -> true
        BootIntent.FirstInstall -> true
        BootIntent.Rebuild -> true
        BootIntent.Repair -> true
        BootIntent.SystemSwitch -> !targetAlreadyReady
        BootIntent.ColdFastPath -> !targetAlreadyReady || explicitOverlay
    }

    /**
     * Decide whether a live [RuntimeProvisioner.Step] emitted mid-boot may promote a silent
     * boot into the blocking modal.
     *
     * Fast-path [RuntimeProvisioner.InstallMode.Update] or finalize warnings MUST NEVER
     * suddenly pop a blocking modal over the chat UI.
     */
    fun shouldPromoteToBlockingOnStep(
        currentlyShowingBlocking: Boolean,
        intent: BootIntent,
        targetAlreadyReady: Boolean,
        stepMode: RuntimeProvisioner.InstallMode?,
    ): Boolean {
        if (currentlyShowingBlocking) return true
        if (intent == BootIntent.ColdFastPath && targetAlreadyReady) {
            return false
        }
        return stepMode == RuntimeProvisioner.InstallMode.FirstInstall ||
            stepMode == RuntimeProvisioner.InstallMode.Rebuild
    }

    /**
     * Compute how long to hold the calm completion checkmark when finishing a boot that had
     * its blocking overlay visible. Returns `0L` if the blocking overlay was never shown.
     */
    fun computeCompletionDwellMs(
        blockingShownAtElapsedMs: Long?,
        nowElapsedMs: Long,
    ): Long {
        if (blockingShownAtElapsedMs == null) return 0L
        val visibleFor = (nowElapsedMs - blockingShownAtElapsedMs).coerceAtLeast(0L)
        val needed = maxOf(COMPLETION_HOLD_MS, MIN_BLOCKING_DWELL_MS - visibleFor)
        return needed.coerceIn(COMPLETION_HOLD_MS, MAX_COMPLETION_DWELL_MS)
    }

    /**
     * Determine which visual surface [CodexRuntimeSetupOverlay] should render for the given
     * combined runtime + app-server host state.
     */
    fun resolveSurface(
        phase: CodexRuntimeController.BootPhase,
        showSetupOverlay: Boolean,
        overlayMinimized: Boolean,
        justCompletedSetup: Boolean,
        hostStatus: CodexAppServerHost.HostStatus,
        bootElapsedMs: Long,
        engineWarmupElapsedMs: Long,
    ): OverlaySurface {
        if (phase == CodexRuntimeController.BootPhase.AwaitingSystemChoice) {
            return OverlaySurface.BlockingModal
        }
        if (phase == CodexRuntimeController.BootPhase.Error) {
            return OverlaySurface.BlockingModal
        }
        if (showSetupOverlay) {
            return if (overlayMinimized) {
                if (phase == CodexRuntimeController.BootPhase.Booting || justCompletedSetup) {
                    OverlaySurface.InlineStatusBanner
                } else {
                    OverlaySurface.None
                }
            } else {
                OverlaySurface.BlockingModal
            }
        }
        // Silent boot (fast-path or switching to an already-installed system):
        // only reveal the slim inline status pill if it actually takes longer than threshold.
        if (phase == CodexRuntimeController.BootPhase.Booting) {
            return if (bootElapsedMs >= FAST_PATH_BANNER_DELAY_MS) {
                OverlaySurface.InlineStatusBanner
            } else {
                OverlaySurface.None
            }
        }
        if (phase == CodexRuntimeController.BootPhase.Ready) {
            return when (hostStatus) {
                is CodexAppServerHost.HostStatus.Starting ->
                    if (engineWarmupElapsedMs >= ENGINE_WARMUP_BANNER_DELAY_MS) {
                        OverlaySurface.InlineStatusBanner
                    } else {
                        OverlaySurface.None
                    }

                is CodexAppServerHost.HostStatus.Failed -> OverlaySurface.InlineStatusBanner
                is CodexAppServerHost.HostStatus.Connected,
                CodexAppServerHost.HostStatus.Stopped,
                -> OverlaySurface.None
            }
        }
        return OverlaySurface.None
    }

    /** Compute monotonic progress fraction for a provisioner step. */
    fun stepFraction(step: RuntimeProvisioner.Step): Float {
        if (step.total <= 0) return 0f
        val base = step.index.toFloat() / step.total.toFloat()
        val sub = (step.subProgress ?: 0f).coerceIn(0f, 1f) / step.total.toFloat()
        return (base + sub).coerceIn(0.02f, 0.99f)
    }

    /** Merge an incoming live provisioner step into the displayed step timeline without flicker. */
    fun mergeLiveSteps(
        current: List<CodexRuntimeController.SetupStepRecord>,
        incoming: RuntimeProvisioner.Step,
    ): List<CodexRuntimeController.SetupStepRecord> {
        val rawKey = incoming.phaseKey?.takeIf { it.isNotBlank() } ?: "step-${incoming.index}"
        val normalizedKey = if (rawKey == "termux.prebuilt") "termux.bootstrap" else rawKey
        val existingIdx = current.indexOfFirst { it.key == normalizedKey }
        val detail = incoming.detail.orEmpty()
        return if (existingIdx >= 0) {
            current.mapIndexed { idx, rec ->
                when {
                    idx < existingIdx -> rec.copy(status = CodexRuntimeController.StepStatus.Done)
                    idx == existingIdx -> rec.copy(
                        label = incoming.label,
                        detail = detail,
                        status = CodexRuntimeController.StepStatus.Active,
                    )

                    else -> rec.copy(status = CodexRuntimeController.StepStatus.Pending)
                }
            }
        } else {
            val marked = current.map { rec ->
                if (rec.status == CodexRuntimeController.StepStatus.Active) {
                    rec.copy(status = CodexRuntimeController.StepStatus.Done)
                } else {
                    rec
                }
            }
            marked + CodexRuntimeController.SetupStepRecord(
                key = normalizedKey,
                label = incoming.label,
                detail = detail,
                status = CodexRuntimeController.StepStatus.Active,
            )
        }
    }

    /** Canonical display tag for the active system & container engine. */
    fun systemTag(system: GuestSystem, engineName: String): String =
        if (system == GuestSystem.Ubuntu) "Ubuntu 24.04 · $engineName" else "Termux · Bionic"
}
