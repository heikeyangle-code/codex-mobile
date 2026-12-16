package app.codex.core.terminal

/**
 * Pure JVM lifecycle, WakeLock, WifiLock, FGS start-mode, and auto-reconnect policy for
 * [CodexEngineService] and `CodexAppServerHost`.
 *
 * Kept strictly free of Android framework types so every edge case is unit-tested on JVM.
 */
object CodexEngineLifecyclePolicy {

    const val ACTION_START = "app.cdx.action.ENGINE_START"
    const val ACTION_STOP = "app.cdx.action.ENGINE_STOP"
    const val ACTION_INTERRUPT_TURN = "app.cdx.action.INTERRUPT_TURN"
    const val ACTION_APPROVE_REQUEST = "app.cdx.action.APPROVE_REQUEST"
    const val ACTION_DECLINE_REQUEST = "app.cdx.action.DECLINE_REQUEST"
    const val ACTION_RECONNECT_ENGINE = "app.cdx.action.RECONNECT_ENGINE"

    const val EXTRA_REQUEST_ID = "app.cdx.extra.REQUEST_ID"
    const val EXTRA_THREAD_ID = "app.cdx.extra.THREAD_ID"

    /** Renewable WakeLock timeout slice (30 minutes), refreshed on every status heartbeat. */
    const val WAKELOCK_SLICE_MS = 30L * 60L * 1000L

    /** Periodic keep-alive lock renewal cadence while active (15 minutes). */
    const val WAKELOCK_RENEW_INTERVAL_MS = 15L * 60L * 1000L

    /** Progressive WebSocket / daemon auto-reconnect backoff window (~30 seconds total). */
    val RECONNECT_BACKOFF_MS: LongArray = longArrayOf(
        250L,
        600L,
        1_500L,
        3_000L,
        5_000L,
        8_000L,
        12_000L,
    )

    enum class StartCommand {
        StartEngine,
        StopEngine,
        InterruptTurn,
        ApproveRequest,
        DeclineRequest,
        ReconnectEngine,
        SystemRestarted,
    }

    data class KeepAliveInputs(
        val booting: Boolean = false,
        val turnRunning: Boolean = false,
        val waitingApproval: Boolean = false,
        val activeTerminalCount: Int = 0,
        val activeSubAgentCount: Int = 0,
        val keepAliveEnabled: Boolean = true,
        val engineAttached: Boolean = false,
    ) {
        val hasActiveWorkload: Boolean
            get() = booting ||
                turnRunning ||
                waitingApproval ||
                activeTerminalCount > 0 ||
                activeSubAgentCount > 0
    }

    fun startCommand(action: String?, systemRestart: Boolean): StartCommand = when {
        action == ACTION_STOP -> StartCommand.StopEngine
        action == ACTION_INTERRUPT_TURN -> StartCommand.InterruptTurn
        action == ACTION_APPROVE_REQUEST -> StartCommand.ApproveRequest
        action == ACTION_DECLINE_REQUEST -> StartCommand.DeclineRequest
        action == ACTION_RECONNECT_ENGINE -> StartCommand.ReconnectEngine
        systemRestart -> StartCommand.SystemRestarted
        else -> StartCommand.StartEngine
    }

    /**
     * Hold a partial CPU WakeLock whenever ANY active Codex workload is running OR background
     * keep-alive is armed while the local app-server is attached — preventing Doze/screen-off
     * from freezing `codex app-server`, Channel B gateway, sub-agents, or interactive PTYs.
     */
    fun shouldHoldWakeLock(inputs: KeepAliveInputs): Boolean =
        inputs.hasActiveWorkload || (inputs.keepAliveEnabled && inputs.engineAttached)

    /** Backward-compatible overload for simple boot/turn checks. */
    fun shouldHoldWakeLock(booting: Boolean, turnRunning: Boolean): Boolean =
        shouldHoldWakeLock(
            KeepAliveInputs(
                booting = booting,
                turnRunning = turnRunning,
                keepAliveEnabled = false,
                engineAttached = false,
            ),
        )

    /**
     * Hold a low-latency/high-perf WifiLock whenever network-bound AI/MCP streams or keep-alive
     * sessions are active so Wi-Fi power-save does not tear down SSE/WebSocket sockets on lock.
     */
    fun shouldHoldWifiLock(inputs: KeepAliveInputs): Boolean =
        inputs.booting ||
            inputs.turnRunning ||
            inputs.waitingApproval ||
            inputs.activeSubAgentCount > 0 ||
            (inputs.keepAliveEnabled && inputs.engineAttached)

    fun shouldServiceRun(inputs: KeepAliveInputs): Boolean =
        inputs.hasActiveWorkload || (inputs.keepAliveEnabled && inputs.engineAttached)

    fun shouldServiceRun(
        keepAlive: Boolean,
        engineAttached: Boolean,
        bootInProgress: Boolean,
        turnRunning: Boolean = false,
    ): Boolean = shouldServiceRun(
        KeepAliveInputs(
            booting = bootInProgress,
            turnRunning = turnRunning,
            keepAliveEnabled = keepAlive,
            engineAttached = engineAttached,
        ),
    )

    /** Use `START_STICKY` whenever keep-alive or active work must survive system restarts. */
    fun shouldUseStickyStartMode(inputs: KeepAliveInputs): Boolean = shouldServiceRun(inputs)

    /**
     * Aligns notification timer refreshes to whole-second boundaries so elapsed counters never drift.
     */
    fun nextCountdownDelayMs(remainingMs: Long): Long {
        if (remainingMs <= 0L) return 0L
        val mod = remainingMs % 1_000L
        return if (mod == 0L) 1_000L else mod
    }
}
