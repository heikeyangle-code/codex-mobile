package app.codex.core.terminal

import android.app.Activity
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-level bridge between `:app` (CodexAppServerHost / CodexNotificationBridge /
 * CodexRuntimeController) and `:core-terminal` ([CodexEngineService], [CodexTerminalManager]).
 *
 * All action callbacks are wired once in `CodexApplication.onCreate()` so notification actions
 * remain 100% functional even when `MainActivity` is backgrounded or destroyed.
 */
object CodexEngineController {

    enum class Phase { Booting, Idle, RunningTurn, WaitingApproval }

    data class ServiceStatus(
        val phase: Phase = Phase.Idle,
        val title: String = "",
        val detail: String = "",
        val runtimeBadge: String = "",
        val progressFraction: Float = 0f,
        val indeterminate: Boolean = true,
        val keepAliveEnabled: Boolean = true,
        val engineAttached: Boolean = false,
        val activeTerminalCount: Int = 0,
        val activeSubAgentCount: Int = 0,
        val activeThreadId: String? = null,
        val startedAtMs: Long = 0L,
        val wakeLockHeld: Boolean = false,
        val wifiLockHeld: Boolean = false,
    ) {
        fun toKeepAliveInputs(): CodexEngineLifecyclePolicy.KeepAliveInputs =
            CodexEngineLifecyclePolicy.KeepAliveInputs(
                booting = phase == Phase.Booting,
                turnRunning = phase == Phase.RunningTurn,
                waitingApproval = phase == Phase.WaitingApproval,
                activeTerminalCount = activeTerminalCount,
                activeSubAgentCount = activeSubAgentCount,
                keepAliveEnabled = keepAliveEnabled,
                engineAttached = engineAttached,
            )
    }

    @Volatile
    var launchActivityClass: Class<out Activity>? = null

    @Volatile
    var smallIconResId: Int = android.R.drawable.stat_notify_sync

    /** Called when the user taps "Stop Engine" on the live FGS notification. */
    @Volatile
    var onStopRequested: (() -> Unit)? = null

    /** Called when the user taps "Interrupt Turn" on the live FGS notification. */
    @Volatile
    var onInterruptTurnRequested: (() -> Unit)? = null

    /**
     * Called when the user taps Allow Once / Decline on a `requestId`-bound approval notification.
     * Signature: `(requestKey: String, approved: Boolean)` — strictly verified by `requestKey`.
     */
    @Volatile
    var onRequestDecision: ((String, Boolean) -> Unit)? = null

    /** Called when the user taps "Reconnect" on an engine disconnect notification. */
    @Volatile
    var onReconnectRequested: (() -> Unit)? = null

    /** Called when Android 15+ invokes `Service.onTimeout` on the FGS. */
    @Volatile
    var onServiceTimeout: (() -> Unit)? = null

    /** Called when a background PTY terminal session finishes `(tabId, title, exitCode)`. */
    @Volatile
    var onTerminalExited: ((Int, String, Int) -> Unit)? = null

    private val _status = MutableStateFlow(ServiceStatus())
    val status: StateFlow<ServiceStatus> = _status.asStateFlow()

    fun updateStatus(transform: (ServiceStatus) -> ServiceStatus) {
        val next = transform(_status.value)
        if (next == _status.value) return
        _status.value = next
        CodexEngineService.requestRefresh()
    }

    fun startForeground(context: Context) {
        val app = context.applicationContext
        val intent = Intent(app, CodexEngineService::class.java)
            .setAction(CodexEngineLifecyclePolicy.ACTION_START)
        runCatching { ContextCompat.startForegroundService(app, intent) }
            .onFailure { Log.w("CodexEngineService", "startForegroundService skipped: ${it.message}") }
    }

    fun stopForeground(context: Context) {
        val app = context.applicationContext
        runCatching { app.stopService(Intent(app, CodexEngineService::class.java)) }
    }

    fun ensureRunningIfNeeded(context: Context) {
        val st = _status.value
        if (CodexEngineLifecyclePolicy.shouldServiceRun(st.toKeepAliveInputs())) {
            startForeground(context)
        }
    }
}

/**
 * Hardened `specialUse` foreground service keeping local `codex app-server`, Ubuntu/Termux
 * runtime, Channel B gateway, sub-agents, and interactive PTY terminals alive across
 * backgrounding, screen lock, and Doze.
 *
 * Manages:
 *  - Renewable `PARTIAL_WAKE_LOCK` (`WAKELOCK_SLICE_MS` refreshed on heartbeat)
 *  - Low-latency / high-perf `WifiManager.WifiLock` so Wi-Fi power-save never drops SSE/WS
 *  - `START_STICKY` while keep-alive or active workloads exist
 *  - Android 16 `ProgressStyle` live FGS notification rendered by [CodexNotificationCenter]
 *  - Exact `requestId`-bound notification action routing
 */
class CodexEngineService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastNotificationPostMs: Long = 0L
    private var pendingRefreshScheduled: Boolean = false
    private var lockRenewScheduled: Boolean = false

    private val lockRenewRunnable = Runnable {
        lockRenewScheduled = false
        syncLocks(CodexEngineController.status.value)
        scheduleLockRenewalIfNeeded(CodexEngineController.status.value)
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        CodexNotificationCenter.ensureChannels(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = CodexEngineLifecyclePolicy.startCommand(
            action = intent?.action,
            systemRestart = intent == null,
        )
        when (command) {
            CodexEngineLifecyclePolicy.StartCommand.StopEngine -> {
                CodexEngineController.onStopRequested?.invoke()
                releaseAllLocks()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            CodexEngineLifecyclePolicy.StartCommand.InterruptTurn -> {
                CodexEngineController.onInterruptTurnRequested?.invoke()
                return currentStartMode()
            }

            CodexEngineLifecyclePolicy.StartCommand.ApproveRequest -> {
                val requestKey = intent?.getStringExtra(CodexEngineLifecyclePolicy.EXTRA_REQUEST_ID)
                if (!requestKey.isNullOrBlank()) {
                    CodexNotificationCenter.cancelApprovalAlert(this, requestKey)
                    CodexEngineController.onRequestDecision?.invoke(requestKey, true)
                }
                return currentStartMode()
            }

            CodexEngineLifecyclePolicy.StartCommand.DeclineRequest -> {
                val requestKey = intent?.getStringExtra(CodexEngineLifecyclePolicy.EXTRA_REQUEST_ID)
                if (!requestKey.isNullOrBlank()) {
                    CodexNotificationCenter.cancelApprovalAlert(this, requestKey)
                    CodexEngineController.onRequestDecision?.invoke(requestKey, false)
                }
                return currentStartMode()
            }

            CodexEngineLifecyclePolicy.StartCommand.ReconnectEngine -> {
                CodexNotificationCenter.cancelEngineDisconnectedAlert(this)
                CodexEngineController.onReconnectRequested?.invoke()
                promoteForegroundAndSync()
                return currentStartMode()
            }

            CodexEngineLifecyclePolicy.StartCommand.SystemRestarted -> {
                val prefs = CodexNotificationPrefsStore.read(this)
                if (!prefs.keepAliveEnabled) {
                    releaseAllLocks()
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                promoteForegroundAndSync()
                CodexEngineController.onReconnectRequested?.invoke()
                return START_STICKY
            }

            CodexEngineLifecyclePolicy.StartCommand.StartEngine -> {
                promoteForegroundAndSync()
                return currentStartMode()
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout reached (startId=$startId, fgsType=$fgsType)")
        CodexEngineController.onServiceTimeout?.invoke()
        releaseAllLocks()
        stopForegroundCompat()
        stopSelf(startId)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        releaseAllLocks()
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    private fun currentStartMode(): Int {
        val st = CodexEngineController.status.value
        return if (CodexEngineLifecyclePolicy.shouldUseStickyStartMode(st.toKeepAliveInputs())) {
            START_STICKY
        } else {
            START_NOT_STICKY
        }
    }

    private fun promoteForegroundAndSync() {
        val st = CodexEngineController.status.value
        val notification = CodexNotificationCenter.buildLiveEngineNotification(this, st)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                CodexNotificationPolicy.ID_LIVE_ENGINE,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(CodexNotificationPolicy.ID_LIVE_ENGINE, notification)
        }
        lastNotificationPostMs = SystemClock.elapsedRealtime()
        syncLocks(st)
        scheduleLockRenewalIfNeeded(st)
    }

    private fun scheduleRefresh() {
        val st = CodexEngineController.status.value
        syncLocks(st)
        scheduleLockRenewalIfNeeded(st)

        if (!CodexEngineLifecyclePolicy.shouldServiceRun(st.toKeepAliveInputs())) {
            releaseAllLocks()
            stopForegroundCompat()
            stopSelf()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val urgent = st.phase == CodexEngineController.Phase.WaitingApproval ||
            st.phase == CodexEngineController.Phase.Idle
        val elapsed = now - lastNotificationPostMs
        if (urgent || elapsed >= MIN_NOTIFY_INTERVAL_MS) {
            postLiveNotification(st)
            return
        }
        if (pendingRefreshScheduled) return
        pendingRefreshScheduled = true
        mainHandler.postDelayed(
            {
                pendingRefreshScheduled = false
                postLiveNotification(CodexEngineController.status.value)
            },
            (MIN_NOTIFY_INTERVAL_MS - elapsed).coerceAtLeast(100L),
        )
    }

    private fun postLiveNotification(st: CodexEngineController.ServiceStatus) {
        lastNotificationPostMs = SystemClock.elapsedRealtime()
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.notify(
                CodexNotificationPolicy.ID_LIVE_ENGINE,
                CodexNotificationCenter.buildLiveEngineNotification(this, st),
            )
        }
    }

    private fun syncLocks(st: CodexEngineController.ServiceStatus) {
        val inputs = st.toKeepAliveInputs()
        val holdWake = CodexEngineLifecyclePolicy.shouldHoldWakeLock(inputs)
        val holdWifi = CodexEngineLifecyclePolicy.shouldHoldWifiLock(inputs)

        if (holdWake) {
            val wl = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "codex:engine-keepalive")
                ?.apply { setReferenceCounted(false) }
                ?.also { wakeLock = it }
            runCatching {
                wl?.acquire(CodexEngineLifecyclePolicy.WAKELOCK_SLICE_MS)
            }
        } else {
            runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        }

        if (holdWifi) {
            val wfl = wifiLock ?: createWifiLock()?.also { wifiLock = it }
            runCatching {
                if (wfl != null && !wfl.isHeld) wfl.acquire()
            }
        } else {
            runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        }

        val wakeHeldNow = wakeLock?.isHeld == true
        val wifiHeldNow = wifiLock?.isHeld == true
        if (st.wakeLockHeld != wakeHeldNow || st.wifiLockHeld != wifiHeldNow) {
            CodexEngineController.updateStatus { cur ->
                cur.copy(wakeLockHeld = wakeHeldNow, wifiLockHeld = wifiHeldNow)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun createWifiLock(): WifiManager.WifiLock? {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return null
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        return runCatching {
            wm.createWifiLock(mode, "codex:network-keepalive").apply { setReferenceCounted(false) }
        }.getOrNull()
    }

    private fun scheduleLockRenewalIfNeeded(st: CodexEngineController.ServiceStatus) {
        val shouldHold = CodexEngineLifecyclePolicy.shouldHoldWakeLock(st.toKeepAliveInputs())
        if (!shouldHold) {
            mainHandler.removeCallbacks(lockRenewRunnable)
            lockRenewScheduled = false
            return
        }
        if (lockRenewScheduled) return
        lockRenewScheduled = true
        mainHandler.postDelayed(lockRenewRunnable, CodexEngineLifecyclePolicy.WAKELOCK_RENEW_INTERVAL_MS)
    }

    private fun releaseAllLocks() {
        mainHandler.removeCallbacks(lockRenewRunnable)
        lockRenewScheduled = false
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
        CodexEngineController.updateStatus { cur ->
            if (!cur.wakeLockHeld && !cur.wifiLockHeld) cur
            else cur.copy(wakeLockHeld = false, wifiLockHeld = false)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        private const val TAG = "CodexEngineService"
        private const val MIN_NOTIFY_INTERVAL_MS = 1_000L

        @Volatile
        private var activeInstance: CodexEngineService? = null

        fun ensureChannel(context: Context) {
            CodexNotificationCenter.ensureChannels(context)
        }

        fun requestRefresh() {
            activeInstance?.let { svc ->
                svc.mainHandler.post { svc.scheduleRefresh() }
            }
        }
    }
}
