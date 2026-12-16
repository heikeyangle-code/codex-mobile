package app.codex.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexEngineLifecyclePolicyTest {

    @Test
    fun startCommandRoutesEveryNotificationAndSystemAction() {
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.StopEngine,
            CodexEngineLifecyclePolicy.startCommand(CodexEngineLifecyclePolicy.ACTION_STOP, systemRestart = false),
        )
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.InterruptTurn,
            CodexEngineLifecyclePolicy.startCommand(CodexEngineLifecyclePolicy.ACTION_INTERRUPT_TURN, systemRestart = false),
        )
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.ApproveRequest,
            CodexEngineLifecyclePolicy.startCommand(CodexEngineLifecyclePolicy.ACTION_APPROVE_REQUEST, systemRestart = false),
        )
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.DeclineRequest,
            CodexEngineLifecyclePolicy.startCommand(CodexEngineLifecyclePolicy.ACTION_DECLINE_REQUEST, systemRestart = false),
        )
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.ReconnectEngine,
            CodexEngineLifecyclePolicy.startCommand(CodexEngineLifecyclePolicy.ACTION_RECONNECT_ENGINE, systemRestart = false),
        )
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.SystemRestarted,
            CodexEngineLifecyclePolicy.startCommand(null, systemRestart = true),
        )
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.StartEngine,
            CodexEngineLifecyclePolicy.startCommand(CodexEngineLifecyclePolicy.ACTION_START, systemRestart = false),
        )
    }

    @Test
    fun wakeLockAndWifiLockProtectEveryActiveWorkloadAndKeepAlive() {
        assertFalse(CodexEngineLifecyclePolicy.shouldHoldWakeLock(booting = false, turnRunning = false))
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWakeLock(booting = true, turnRunning = false))
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWakeLock(booting = false, turnRunning = true))

        // Waiting for user approval must hold both CPU WakeLock and WifiLock so the session never freezes.
        val awaiting = CodexEngineLifecyclePolicy.KeepAliveInputs(
            waitingApproval = true,
            keepAliveEnabled = false,
            engineAttached = true,
        )
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWakeLock(awaiting))
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWifiLock(awaiting))
        assertTrue(CodexEngineLifecyclePolicy.shouldUseStickyStartMode(awaiting))

        // Active background PTY terminal holds WakeLock and keeps FGS alive even when keepAlive is off.
        val bgTerm = CodexEngineLifecyclePolicy.KeepAliveInputs(
            activeTerminalCount = 1,
            keepAliveEnabled = false,
            engineAttached = false,
        )
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWakeLock(bgTerm))
        assertTrue(CodexEngineLifecyclePolicy.shouldServiceRun(bgTerm))

        // Active sub-agent holds both WakeLock and WifiLock.
        val subAgent = CodexEngineLifecyclePolicy.KeepAliveInputs(
            activeSubAgentCount = 2,
            keepAliveEnabled = false,
            engineAttached = true,
        )
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWakeLock(subAgent))
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWifiLock(subAgent))

        // Idle with keep-alive enabled + attached engine stays alive with both locks.
        val keepAliveIdle = CodexEngineLifecyclePolicy.KeepAliveInputs(
            keepAliveEnabled = true,
            engineAttached = true,
        )
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWakeLock(keepAliveIdle))
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWifiLock(keepAliveIdle))
        assertTrue(CodexEngineLifecyclePolicy.shouldUseStickyStartMode(keepAliveIdle))

        // Completely idle with keep-alive disabled releases all locks and stops FGS.
        val fullyIdle = CodexEngineLifecyclePolicy.KeepAliveInputs(
            keepAliveEnabled = false,
            engineAttached = true,
        )
        assertFalse(CodexEngineLifecyclePolicy.shouldHoldWakeLock(fullyIdle))
        assertFalse(CodexEngineLifecyclePolicy.shouldHoldWifiLock(fullyIdle))
        assertFalse(CodexEngineLifecyclePolicy.shouldServiceRun(fullyIdle))
        assertFalse(CodexEngineLifecyclePolicy.shouldUseStickyStartMode(fullyIdle))
    }

    @Test
    fun serviceKeepAliveMatrixMatchesPolicy() {
        assertTrue(CodexEngineLifecyclePolicy.shouldServiceRun(keepAlive = false, engineAttached = false, bootInProgress = true))
        assertFalse(CodexEngineLifecyclePolicy.shouldServiceRun(keepAlive = false, engineAttached = true, bootInProgress = false, turnRunning = false))
        assertTrue(CodexEngineLifecyclePolicy.shouldServiceRun(keepAlive = true, engineAttached = true, bootInProgress = false, turnRunning = false))
        assertTrue(CodexEngineLifecyclePolicy.shouldServiceRun(keepAlive = false, engineAttached = true, bootInProgress = false, turnRunning = true))
    }

    @Test
    fun reconnectBackoffIsStrictlyMonotonicAndResilient() {
        val backoff = CodexEngineLifecyclePolicy.RECONNECT_BACKOFF_MS
        assertTrue(backoff.size >= 6)
        assertTrue(backoff.sum() >= 25_000L)
        for (i in 1 until backoff.size) {
            assertTrue(backoff[i] > backoff[i - 1])
        }
    }

    @Test
    fun countdownAlignsToSecondBoundaries() {
        assertEquals(0L, CodexEngineLifecyclePolicy.nextCountdownDelayMs(0L))
        assertEquals(250L, CodexEngineLifecyclePolicy.nextCountdownDelayMs(1250L))
        assertEquals(1000L, CodexEngineLifecyclePolicy.nextCountdownDelayMs(2000L))
    }
}
