package app.codex.ui.runtime

import app.codex.core.runtime.RuntimeProvisioner
import app.codex.runtime.CodexAppServerHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexBootOverlayPolicyTest {

    @Test
    fun coldFastPathOnInstalledSystemNeverFlashesBlockingOverlay() {
        assertFalse(
            CodexBootOverlayPolicy.shouldShowBlockingAtStart(
                intent = CodexBootOverlayPolicy.BootIntent.ColdFastPath,
                targetAlreadyReady = true,
                explicitOverlay = false,
            ),
        )

        // Regression test: fast-path warnings or incremental updates MUST NEVER promote to BlockingModal.
        assertFalse(
            CodexBootOverlayPolicy.shouldPromoteToBlockingOnStep(
                currentlyShowingBlocking = false,
                intent = CodexBootOverlayPolicy.BootIntent.ColdFastPath,
                targetAlreadyReady = true,
                stepMode = RuntimeProvisioner.InstallMode.FirstInstall,
            ),
        )
        assertFalse(
            CodexBootOverlayPolicy.shouldPromoteToBlockingOnStep(
                currentlyShowingBlocking = false,
                intent = CodexBootOverlayPolicy.BootIntent.ColdFastPath,
                targetAlreadyReady = true,
                stepMode = RuntimeProvisioner.InstallMode.Update,
            ),
        )
    }

    @Test
    fun fastBootAndFastEngineWarmupShowZeroChrome() {
        // Under 450ms fast-path boot check -> None
        assertEquals(
            CodexBootOverlayPolicy.OverlaySurface.None,
            CodexBootOverlayPolicy.resolveSurface(
                phase = CodexRuntimeController.BootPhase.Booting,
                showSetupOverlay = false,
                overlayMinimized = false,
                justCompletedSetup = false,
                hostStatus = CodexAppServerHost.HostStatus.Stopped,
                bootElapsedMs = 120L,
                engineWarmupElapsedMs = 0L,
            ),
        )

        // Under 650ms engine connect -> None
        assertEquals(
            CodexBootOverlayPolicy.OverlaySurface.None,
            CodexBootOverlayPolicy.resolveSurface(
                phase = CodexRuntimeController.BootPhase.Ready,
                showSetupOverlay = false,
                overlayMinimized = false,
                justCompletedSetup = false,
                hostStatus = CodexAppServerHost.HostStatus.Starting("Starting…"),
                bootElapsedMs = 0L,
                engineWarmupElapsedMs = 400L,
            ),
        )
    }

    @Test
    fun slowEngineWarmupOrFailureUsesNonBlockingInlineCapsule() {
        assertEquals(
            CodexBootOverlayPolicy.OverlaySurface.InlineStatusBanner,
            CodexBootOverlayPolicy.resolveSurface(
                phase = CodexRuntimeController.BootPhase.Ready,
                showSetupOverlay = false,
                overlayMinimized = false,
                justCompletedSetup = false,
                hostStatus = CodexAppServerHost.HostStatus.Starting("Starting…"),
                bootElapsedMs = 0L,
                engineWarmupElapsedMs = CodexBootOverlayPolicy.ENGINE_WARMUP_BANNER_DELAY_MS,
            ),
        )

        assertEquals(
            CodexBootOverlayPolicy.OverlaySurface.InlineStatusBanner,
            CodexBootOverlayPolicy.resolveSurface(
                phase = CodexRuntimeController.BootPhase.Ready,
                showSetupOverlay = false,
                overlayMinimized = false,
                justCompletedSetup = false,
                hostStatus = CodexAppServerHost.HostStatus.Failed("Connection lost"),
                bootElapsedMs = 0L,
                engineWarmupElapsedMs = 0L,
            ),
        )
    }

    @Test
    fun systemSwitchUsesInlineForReadyTargetAndBlockingForUninstalledTarget() {
        assertFalse(
            CodexBootOverlayPolicy.shouldShowBlockingAtStart(
                intent = CodexBootOverlayPolicy.BootIntent.SystemSwitch,
                targetAlreadyReady = true,
                explicitOverlay = false,
            ),
        )
        assertTrue(
            CodexBootOverlayPolicy.shouldShowBlockingAtStart(
                intent = CodexBootOverlayPolicy.BootIntent.SystemSwitch,
                targetAlreadyReady = false,
                explicitOverlay = false,
            ),
        )
        assertTrue(
            CodexBootOverlayPolicy.shouldShowBlockingAtStart(
                intent = CodexBootOverlayPolicy.BootIntent.Rebuild,
                targetAlreadyReady = true,
                explicitOverlay = false,
            ),
        )
        assertTrue(
            CodexBootOverlayPolicy.shouldShowBlockingAtStart(
                intent = CodexBootOverlayPolicy.BootIntent.Repair,
                targetAlreadyReady = true,
                explicitOverlay = false,
            ),
        )
    }

    @Test
    fun completionDwellEnforcesAntiFlickerHysteresis() {
        assertEquals(0L, CodexBootOverlayPolicy.computeCompletionDwellMs(null, 5_000L))

        // Overlay just appeared 100ms ago -> must hold >= MIN_BLOCKING_DWELL_MS - 100ms (650ms)
        val fastFinish = CodexBootOverlayPolicy.computeCompletionDwellMs(
            blockingShownAtElapsedMs = 1_000L,
            nowElapsedMs = 1_100L,
        )
        assertTrue(fastFinish in CodexBootOverlayPolicy.COMPLETION_HOLD_MS..CodexBootOverlayPolicy.MAX_COMPLETION_DWELL_MS)

        // Overlay was visible for 10 seconds -> calm completion hold (650ms)
        val longFinish = CodexBootOverlayPolicy.computeCompletionDwellMs(
            blockingShownAtElapsedMs = 1_000L,
            nowElapsedMs = 11_000L,
        )
        assertEquals(CodexBootOverlayPolicy.COMPLETION_HOLD_MS, longFinish)
    }

    @Test
    fun mergeLiveStepsNormalizesPrebuiltAndAdvancesPriorStepsToDone() {
        val skeleton = listOf(
            CodexRuntimeController.SetupStepRecord("termux.preflight", "Preflight", status = CodexRuntimeController.StepStatus.Active),
            CodexRuntimeController.SetupStepRecord("termux.bootstrap", "Bootstrap"),
            CodexRuntimeController.SetupStepRecord("termux.verify", "Verify"),
        )
        val merged = CodexBootOverlayPolicy.mergeLiveSteps(
            current = skeleton,
            incoming = RuntimeProvisioner.Step(
                label = "Unpacking prebuilt Termux",
                index = 1,
                total = 6,
                detail = "50%",
                subProgress = 0.5f,
                mode = RuntimeProvisioner.InstallMode.FirstInstall,
                phaseKey = "termux.prebuilt",
            ),
        )
        assertEquals(3, merged.size)
        assertEquals(CodexRuntimeController.StepStatus.Done, merged[0].status)
        assertEquals(CodexRuntimeController.StepStatus.Active, merged[1].status)
        assertEquals("Unpacking prebuilt Termux", merged[1].label)
        assertEquals("50%", merged[1].detail)
        assertEquals(CodexRuntimeController.StepStatus.Pending, merged[2].status)
    }
}
