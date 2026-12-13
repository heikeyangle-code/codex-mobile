package app.codex.core.terminal

/**
 * Pure JVM lifecycle policy for [CodexEngineService]: WakeLock discipline,
 * foreground keep-alive, and notification timer alignment.
 */
object CodexEngineLifecyclePolicy {

    const val ACTION_START = "app.cdx.action.START_ENGINE"
    const val ACTION_STOP = "app.cdx.action.STOP_ENGINE"

    enum class StartCommand { StartEngine, StopEngine }

    fun startCommand(action: String?, systemRestart: Boolean): StartCommand = when {
        action == ACTION_STOP -> StartCommand.StopEngine
        systemRestart -> StartCommand.StopEngine
        else -> StartCommand.StartEngine
    }

    fun shouldHoldWakeLock(
        booting: Boolean,
        turnRunning: Boolean,
    ): Boolean = booting || turnRunning

    fun shouldServiceRun(
        keepAlive: Boolean,
        engineAttached: Boolean,
        bootInProgress: Boolean,
        turnRunning: Boolean = false,
    ): Boolean = bootInProgress || (engineAttached && (keepAlive || turnRunning))

    fun nextCountdownDelayMs(remainingMs: Long): Long {
        if (remainingMs <= 0L) return 0L
        val shownSeconds = (remainingMs + 999L) / 1000L
        val untilNextSecond = remainingMs - (shownSeconds - 1L) * 1000L
        return untilNextSecond.coerceIn(1L, MAX_COUNTDOWN_SLEEP_MS)
    }

    const val MAX_COUNTDOWN_SLEEP_MS = 1000L
}
