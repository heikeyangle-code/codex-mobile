package app.codex.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexEngineLifecyclePolicyTest {

    @Test
    fun stopActionAndSystemRestartStopService() {
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.StopEngine,
            CodexEngineLifecyclePolicy.startCommand(CodexEngineLifecyclePolicy.ACTION_STOP, systemRestart = false),
        )
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.StopEngine,
            CodexEngineLifecyclePolicy.startCommand(null, systemRestart = true),
        )
        assertEquals(
            CodexEngineLifecyclePolicy.StartCommand.StartEngine,
            CodexEngineLifecyclePolicy.startCommand(CodexEngineLifecyclePolicy.ACTION_START, systemRestart = false),
        )
    }

    @Test
    fun wakeLockHeldOnlyDuringBootOrActiveTurn() {
        assertFalse(CodexEngineLifecyclePolicy.shouldHoldWakeLock(booting = false, turnRunning = false))
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWakeLock(booting = true, turnRunning = false))
        assertTrue(CodexEngineLifecyclePolicy.shouldHoldWakeLock(booting = false, turnRunning = true))
    }

    @Test
    fun serviceKeepAliveMatrixMatchesPolicy() {
        assertTrue(CodexEngineLifecyclePolicy.shouldServiceRun(keepAlive = false, engineAttached = false, bootInProgress = true))
        assertFalse(CodexEngineLifecyclePolicy.shouldServiceRun(keepAlive = false, engineAttached = true, bootInProgress = false, turnRunning = false))
        assertTrue(CodexEngineLifecyclePolicy.shouldServiceRun(keepAlive = true, engineAttached = true, bootInProgress = false, turnRunning = false))
        assertTrue(CodexEngineLifecyclePolicy.shouldServiceRun(keepAlive = false, engineAttached = true, bootInProgress = false, turnRunning = true))
    }

    @Test
    fun countdownAlignsToSecondBoundaries() {
        assertEquals(0L, CodexEngineLifecyclePolicy.nextCountdownDelayMs(0L))
        assertEquals(250L, CodexEngineLifecyclePolicy.nextCountdownDelayMs(1250L))
        assertEquals(1000L, CodexEngineLifecyclePolicy.nextCountdownDelayMs(2000L))
    }
}
