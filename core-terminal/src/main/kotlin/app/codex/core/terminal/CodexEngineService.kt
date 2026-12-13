package app.codex.core.terminal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.codex.core.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Decoupled runtime status feed consumed by [CodexEngineService].
 */
object CodexEngineController {
    data class ServiceStatus(
        val phase: Phase = Phase.Idle,
        val headline: String = "",
        val detail: String = "",
        val progressPercent: Int = 0,
        val indeterminate: Boolean = false,
        val keepAlive: Boolean = true,
        val engineAttached: Boolean = false,
    )

    enum class Phase { Idle, Booting, RunningTurn, WaitingApproval }

    private val _status = MutableStateFlow(ServiceStatus())
    val status: StateFlow<ServiceStatus> = _status.asStateFlow()

    @Volatile
    var onStopRequested: (() -> Unit)? = null

    @Volatile
    var onQuickApprovalAction: ((approved: Boolean) -> Unit)? = null

    @Volatile
    var launchActivityClass: Class<*>? = null

    @Volatile
    var smallIconResId: Int = android.R.drawable.stat_notify_sync

    fun updateStatus(transform: (ServiceStatus) -> ServiceStatus) {
        _status.value = transform(_status.value)
        CodexEngineService.notifyStatusChanged()
    }

    fun startForeground(context: Context) {
        val intent = Intent(context, CodexEngineService::class.java).apply {
            action = CodexEngineLifecyclePolicy.ACTION_START
        }
        ContextCompat.startForegroundService(context.applicationContext, intent)
    }

    fun stopForeground(context: Context) {
        val intent = Intent(context, CodexEngineService::class.java).apply {
            action = CodexEngineLifecyclePolicy.ACTION_STOP
        }
        runCatching { context.applicationContext.startService(intent) }
    }
}

/**
 * `specialUse` Foreground Service keeping the local Codex App Server and active
 * turns alive across backgrounding and screen lock, featuring Android 16 (API 36)
 * `Notification.ProgressStyle` Live Updates with 350ms trailing-edge throttling
 * and one-tap Lockscreen Approve/Decline actions.
 */
class CodexEngineService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastPostedAtMs: Long = 0L
    private var pendingPost: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_QUICK_APPROVE -> {
                CodexEngineController.onQuickApprovalAction?.invoke(true)
                scheduleRefresh()
                return START_NOT_STICKY
            }
            ACTION_QUICK_DECLINE -> {
                CodexEngineController.onQuickApprovalAction?.invoke(false)
                scheduleRefresh()
                return START_NOT_STICKY
            }
        }
        val command = CodexEngineLifecyclePolicy.startCommand(
            action = intent?.action,
            systemRestart = intent == null,
        )
        if (command == CodexEngineLifecyclePolicy.StartCommand.StopEngine) {
            CodexEngineController.onStopRequested?.invoke()
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification(CodexEngineController.status.value)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        syncWakeLock(CodexEngineController.status.value)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        releaseWakeLock()
        stopSelf()
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        pendingPost?.let { mainHandler.removeCallbacks(it) }
        pendingPost = null
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    internal fun scheduleRefresh() {
        val st = CodexEngineController.status.value
        syncWakeLock(st)
        val urgent = st.phase == CodexEngineController.Phase.WaitingApproval ||
            st.phase == CodexEngineController.Phase.Idle
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastPostedAtMs
        if (urgent || elapsed >= THROTTLE_MS) {
            pendingPost?.let { mainHandler.removeCallbacks(it) }
            pendingPost = null
            postNotification(st)
        } else if (pendingPost == null) {
            val task = Runnable {
                pendingPost = null
                postNotification(CodexEngineController.status.value)
            }
            pendingPost = task
            mainHandler.postDelayed(task, THROTTLE_MS - elapsed)
        }
    }

    private fun postNotification(st: CodexEngineController.ServiceStatus) {
        lastPostedAtMs = SystemClock.elapsedRealtime()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(st))
    }

    private fun syncWakeLock(st: CodexEngineController.ServiceStatus) {
        val hold = CodexEngineLifecyclePolicy.shouldHoldWakeLock(
            booting = st.phase == CodexEngineController.Phase.Booting,
            turnRunning = st.phase == CodexEngineController.Phase.RunningTurn,
        )
        if (hold) acquireWakeLock() else releaseWakeLock()
    }

    private fun acquireWakeLock() {
        val current = wakeLock
        if (current != null && current.isHeld) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "codex:engine").apply {
            setReferenceCounted(false)
        }
        runCatching { wl.acquire(WAKELOCK_SAFETY_TIMEOUT_MS) }
        wakeLock = wl
    }

    private fun releaseWakeLock() {
        wakeLock?.let { wl ->
            runCatching { if (wl.isHeld) wl.release() }
        }
        wakeLock = null
    }

    private fun buildNotification(st: CodexEngineController.ServiceStatus): Notification {
        val openPending = CodexEngineController.launchActivityClass?.let { cls ->
            val openIntent = Intent(this, cls).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val title = st.headline.ifBlank {
            when (st.phase) {
                CodexEngineController.Phase.Booting -> tr("Codex 正在准备运行环境", "Codex preparing runtime")
                CodexEngineController.Phase.RunningTurn -> tr("Codex 正在执行任务", "Codex running turn")
                CodexEngineController.Phase.WaitingApproval -> tr("Codex 等待你的审批", "Codex awaiting approval")
                CodexEngineController.Phase.Idle -> tr("Codex 运行时已就绪", "Codex runtime ready")
            }
        }
        val showProgress = st.phase == CodexEngineController.Phase.Booting ||
            st.phase == CodexEngineController.Phase.RunningTurn
        val icon = CodexEngineController.smallIconResId

        if (showProgress && Build.VERSION.SDK_INT >= 36) {
            val style = Notification.ProgressStyle()
                .addProgressSegment(Notification.ProgressStyle.Segment(100))
                .setStyledByProgress(true)
            if (st.indeterminate) {
                style.setProgressIndeterminate(true)
            } else {
                style.setProgress(st.progressPercent.coerceIn(0, 100))
            }
            return Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(icon)
                .setContentTitle(title)
                .apply {
                    if (st.detail.isNotBlank()) setContentText(st.detail)
                    if (openPending != null) setContentIntent(openPending)
                }
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setStyle(style)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setOngoing(true)
            .setSilent(st.phase != CodexEngineController.Phase.WaitingApproval)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (st.detail.isNotBlank()) builder.setContentText(st.detail)
        if (openPending != null) builder.setContentIntent(openPending)
        if (showProgress) {
            builder.setProgress(100, st.progressPercent.coerceIn(0, 100), st.indeterminate)
        }
        if (st.phase == CodexEngineController.Phase.WaitingApproval) {
            val approvePi = PendingIntent.getService(
                this,
                7002,
                Intent(this, CodexEngineService::class.java).setAction(ACTION_QUICK_APPROVE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val declinePi = PendingIntent.getService(
                this,
                7003,
                Intent(this, CodexEngineService::class.java).setAction(ACTION_QUICK_DECLINE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, tr("允许", "Approve"), approvePi)
            builder.addAction(0, tr("拒绝", "Decline"), declinePi)
        }
        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "codex_engine_channel"
        const val ACTION_QUICK_APPROVE = "app.codex.action.QUICK_APPROVE"
        const val ACTION_QUICK_DECLINE = "app.codex.action.QUICK_DECLINE"
        private const val NOTIFICATION_ID = 7001
        private const val THROTTLE_MS = 350L
        private const val WAKELOCK_SAFETY_TIMEOUT_MS = 6L * 60L * 60L * 1000L

        @Volatile
        private var activeInstance: CodexEngineService? = null

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val importance = if (Build.VERSION.SDK_INT >= 36) {
                NotificationManager.IMPORTANCE_DEFAULT
            } else {
                NotificationManager.IMPORTANCE_LOW
            }
            val channel = NotificationChannel(
                CHANNEL_ID,
                tr("Codex 运行时与实时进度", "Codex Live Progress & Runtime"),
                importance,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }

        internal fun notifyStatusChanged() {
            val svc = activeInstance ?: return
            svc.mainHandler.post { svc.scheduleRefresh() }
        }
    }
}
