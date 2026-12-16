package app.codex.core.terminal

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.codex.core.i18n.tr
import java.util.concurrent.ConcurrentHashMap

/**
 * Ground-up Android notification renderer & channel manager for Codex for Android.
 *
 * Manages 4 dedicated channels aligned with `openai/codex` lifecycle:
 *  1. `codex_live_engine` — Persistent foreground keep-alive & Android 16 `ProgressStyle` live turn progress
 *  2. `codex_action_required` — High-priority `ServerRequest` alerts with `requestId`-bound safe actions
 *  3. `codex_turn_results` — Turn completed / failed / interrupted & engine disconnect alerts
 *  4. `codex_background_tasks` — Sub-agent completion & background PTY terminal exit alerts
 */
object CodexNotificationCenter {

    private val postedApprovalKeys = ConcurrentHashMap.newKeySet<String>()

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Creates or refreshes all 4 bilingual notification channels (idempotent, zero cold-start cost). */
    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val liveImportance = if (Build.VERSION.SDK_INT >= 36) {
            NotificationManager.IMPORTANCE_DEFAULT
        } else {
            NotificationManager.IMPORTANCE_LOW
        }
        val liveChannel = NotificationChannel(
            CodexNotificationPolicy.CHANNEL_LIVE_ENGINE,
            tr("Codex 实时引擎与进度", "Codex Live Engine & Progress"),
            liveImportance,
        ).apply {
            description = tr(
                "保持本地 Codex 服务、双系统容器、网关与终端后台持续运行，并展示实时任务进度",
                "Keeps local Codex App Server, container runtime, gateway, and terminals alive with live progress",
            )
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }

        val actionChannel = NotificationChannel(
            CodexNotificationPolicy.CHANNEL_ACTION_REQUIRED,
            tr("需要审批与人工响应", "Approvals & Input Required"),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = tr(
                "命令执行审批、文件修改审批、权限请求、提问输入与 MCP 交互请求",
                "Command approvals, file patch approvals, permissions, user input prompts, and MCP elicitations",
            )
            setShowBadge(true)
            enableVibration(true)
        }

        val resultsChannel = NotificationChannel(
            CodexNotificationPolicy.CHANNEL_TURN_RESULTS,
            tr("任务结果与异常告警", "Task Results & Alerts"),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = tr(
                "后台轮次完成摘要、执行失败提醒以及服务异常断连告警",
                "Background turn completion summaries, failures, and engine disconnect alerts",
            )
            setShowBadge(true)
        }

        val bgTasksChannel = NotificationChannel(
            CodexNotificationPolicy.CHANNEL_BACKGROUND_TASKS,
            tr("子代理与后台终端动态", "Sub-Agents & Background Terminals"),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = tr(
                "子代理完成/失败以及后台 PTY 终端命令退出通知",
                "Sub-agent completion/failure updates and background PTY terminal exit alerts",
            )
            setShowBadge(false)
        }

        nm.createNotificationChannels(listOf(liveChannel, actionChannel, resultsChannel, bgTasksChannel))
    }

    /** Builds the persistent FGS Live Engine & Turn Progress notification. */
    fun buildLiveEngineNotification(
        context: Context,
        st: CodexEngineController.ServiceStatus,
    ): Notification {
        ensureChannels(context)
        val icon = CodexEngineController.smallIconResId
        val openPending = buildDeepLinkPendingIntent(
            context = context,
            requestCode = 1001,
            deepLink = CodexNotificationPolicy.DeepLink(
                route = CodexNotificationPolicy.TargetRoute.Chat,
                threadId = st.activeThreadId,
            ),
        )

        val runtimeSuffix = st.runtimeBadge.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        val title = st.title.ifBlank {
            when (st.phase) {
                CodexEngineController.Phase.Booting -> tr("Codex 正在准备运行环境", "Codex preparing runtime")
                CodexEngineController.Phase.RunningTurn -> tr("Codex 正在执行任务", "Codex running turn")
                CodexEngineController.Phase.WaitingApproval -> tr("Codex 等待你的响应", "Codex awaiting response")
                CodexEngineController.Phase.Idle -> tr("Codex 后台保活运行中", "Codex running in background")
            }
        } + runtimeSuffix

        val metaParts = buildList {
            if (st.detail.isNotBlank()) add(st.detail)
            if (st.activeSubAgentCount > 0) {
                add(tr("${st.activeSubAgentCount} 个子代理", "${st.activeSubAgentCount} sub-agent(s)"))
            }
            if (st.activeTerminalCount > 0) {
                add(tr("${st.activeTerminalCount} 个终端", "${st.activeTerminalCount} terminal(s)"))
            }
        }
        val subtitle = metaParts.joinToString(" · ").ifBlank {
            tr("本地引擎已连接，切换后台不断连", "Local engine attached; stays alive in background")
        }

        val showProgress = st.phase == CodexEngineController.Phase.Booting ||
            st.phase == CodexEngineController.Phase.RunningTurn

        val interruptPending = PendingIntent.getService(
            context,
            1002,
            Intent(context, CodexEngineService::class.java).setAction(CodexEngineLifecyclePolicy.ACTION_INTERRUPT_TURN),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPending = PendingIntent.getService(
            context,
            1003,
            Intent(context, CodexEngineService::class.java).setAction(CodexEngineLifecyclePolicy.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val terminalPending = buildDeepLinkPendingIntent(
            context = context,
            requestCode = 1004,
            deepLink = CodexNotificationPolicy.DeepLink(route = CodexNotificationPolicy.TargetRoute.Terminal),
        )

        if (Build.VERSION.SDK_INT >= 36) {
            val builder = Notification.Builder(context, CodexNotificationPolicy.CHANNEL_LIVE_ENGINE)
                .setSmallIcon(icon)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setRequestPromotedOngoing(true)
                .setShortCriticalText(
                    when (st.phase) {
                        CodexEngineController.Phase.Booting -> tr("启动中", "Starting")
                        CodexEngineController.Phase.RunningTurn -> tr("执行中", "Running")
                        CodexEngineController.Phase.WaitingApproval -> tr("待审批", "Approve")
                        CodexEngineController.Phase.Idle -> tr("保活中", "Alive")
                    },
                )
            if (openPending != null) builder.setContentIntent(openPending)
            if (st.startedAtMs > 0L && st.phase == CodexEngineController.Phase.RunningTurn) {
                builder.setWhen(st.startedAtMs).setShowWhen(true).setUsesChronometer(true)
            }
            if (showProgress) {
                val style = Notification.ProgressStyle()
                    .setStyledByProgress(true)
                    .setProgressIndeterminate(st.indeterminate)
                if (!st.indeterminate) {
                    val pct = (st.progressFraction.coerceIn(0f, 1f) * 100f).toInt()
                    style.setProgress(pct)
                    style.addProgressSegment(
                        Notification.ProgressStyle.Segment(100).setColor(Color.parseColor("#3B82F6")),
                    )
                }
                builder.setStyle(style)
            }
            if (st.phase == CodexEngineController.Phase.RunningTurn) {
                builder.addAction(
                    Notification.Action.Builder(null, tr("中断任务", "Interrupt"), interruptPending).build(),
                )
            } else if (st.activeTerminalCount > 0 && terminalPending != null) {
                builder.addAction(
                    Notification.Action.Builder(null, tr("打开终端", "Terminal"), terminalPending).build(),
                )
            }
            builder.addAction(
                Notification.Action.Builder(null, tr("停止引擎", "Stop"), stopPending).build(),
            )
            return builder.build()
        }

        val compat = NotificationCompat.Builder(context, CodexNotificationPolicy.CHANNEL_LIVE_ENGINE)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(subtitle))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (openPending != null) compat.setContentIntent(openPending)
        if (st.startedAtMs > 0L && st.phase == CodexEngineController.Phase.RunningTurn) {
            compat.setWhen(st.startedAtMs).setShowWhen(true).setUsesChronometer(true)
        }
        if (showProgress) {
            val pct = (st.progressFraction.coerceIn(0f, 1f) * 100f).toInt()
            compat.setProgress(100, pct, st.indeterminate)
        }
        if (st.phase == CodexEngineController.Phase.RunningTurn) {
            compat.addAction(0, tr("中断任务", "Interrupt"), interruptPending)
        } else if (st.activeTerminalCount > 0 && terminalPending != null) {
            compat.addAction(0, tr("打开终端", "Terminal"), terminalPending)
        }
        compat.addAction(0, tr("停止引擎", "Stop"), stopPending)
        return compat.build()
    }

    /** Posts a high-priority `ServerRequest` alert with `requestId`-bound safe interactive actions. */
    fun postApprovalAlert(context: Context, alert: CodexNotificationPolicy.ApprovalAlert) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = CodexNotificationPolicy.approvalNotificationId(alert.requestKey)
        val deepLink = CodexNotificationPolicy.DeepLink(
            route = CodexNotificationPolicy.TargetRoute.Chat,
            threadId = alert.threadId,
            requestId = alert.requestKey,
        )
        val openPending = buildDeepLinkPendingIntent(context, notifId * 10 + 1, deepLink)
        val mode = CodexNotificationPolicy.actionModeForApproval(alert.category, alert.commandPreview)

        val builder = NotificationCompat.Builder(context, CodexNotificationPolicy.CHANNEL_ACTION_REQUIRED)
            .setSmallIcon(CodexEngineController.smallIconResId)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
        if (openPending != null) builder.setContentIntent(openPending)

        when (mode) {
            CodexNotificationPolicy.ApprovalActionMode.ApproveAndDecline -> {
                val approveIntent = Intent(context, CodexEngineService::class.java).apply {
                    action = CodexEngineLifecyclePolicy.ACTION_APPROVE_REQUEST
                    putExtra(CodexEngineLifecyclePolicy.EXTRA_REQUEST_ID, alert.requestKey)
                    alert.threadId?.let { putExtra(CodexEngineLifecyclePolicy.EXTRA_THREAD_ID, it) }
                }
                val declineIntent = Intent(context, CodexEngineService::class.java).apply {
                    action = CodexEngineLifecyclePolicy.ACTION_DECLINE_REQUEST
                    putExtra(CodexEngineLifecyclePolicy.EXTRA_REQUEST_ID, alert.requestKey)
                    alert.threadId?.let { putExtra(CodexEngineLifecyclePolicy.EXTRA_THREAD_ID, it) }
                }
                val approvePi = PendingIntent.getService(
                    context,
                    notifId * 10 + 2,
                    approveIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val declinePi = PendingIntent.getService(
                    context,
                    notifId * 10 + 3,
                    declineIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(0, tr("允许一次", "Allow Once"), approvePi)
                builder.addAction(0, tr("拒绝", "Decline"), declinePi)
            }

            CodexNotificationPolicy.ApprovalActionMode.ReviewAndDecline -> {
                if (openPending != null) {
                    builder.addAction(0, tr("进入审核", "Review"), openPending)
                }
                val declineIntent = Intent(context, CodexEngineService::class.java).apply {
                    action = CodexEngineLifecyclePolicy.ACTION_DECLINE_REQUEST
                    putExtra(CodexEngineLifecyclePolicy.EXTRA_REQUEST_ID, alert.requestKey)
                    alert.threadId?.let { putExtra(CodexEngineLifecyclePolicy.EXTRA_THREAD_ID, it) }
                }
                val declinePi = PendingIntent.getService(
                    context,
                    notifId * 10 + 3,
                    declineIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(0, tr("拒绝", "Decline"), declinePi)
            }

            CodexNotificationPolicy.ApprovalActionMode.ReviewOnly -> {
                if (openPending != null) {
                    builder.addAction(0, tr("立即处理", "Respond"), openPending)
                }
            }
        }

        postedApprovalKeys.add(alert.requestKey)
        runCatching { NotificationManagerCompat.from(context).notify(notifId, builder.build()) }
    }

    fun cancelApprovalAlert(context: Context, requestKey: String) {
        postedApprovalKeys.remove(requestKey)
        val notifId = CodexNotificationPolicy.approvalNotificationId(requestKey)
        runCatching { NotificationManagerCompat.from(context).cancel(notifId) }
    }

    fun cancelResolvedApprovals(context: Context, activeRequestKeys: Set<String>) {
        val iterator = postedApprovalKeys.iterator()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (key !in activeRequestKeys) {
                iterator.remove()
                runCatching {
                    NotificationManagerCompat.from(context)
                        .cancel(CodexNotificationPolicy.approvalNotificationId(key))
                }
            }
        }
    }

    /** Posts a Turn Completed / Failed / Interrupted alert with direct deep link to `threadId`. */
    fun postTurnResultAlert(context: Context, alert: CodexNotificationPolicy.TurnResultAlert) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = CodexNotificationPolicy.turnResultNotificationId(alert.threadId)
        val openPending = buildDeepLinkPendingIntent(
            context = context,
            requestCode = notifId * 10 + 1,
            deepLink = CodexNotificationPolicy.DeepLink(
                route = CodexNotificationPolicy.TargetRoute.Chat,
                threadId = alert.threadId,
            ),
        )
        val titlePrefix = when (alert.outcome) {
            CodexNotificationPolicy.TurnOutcome.Completed -> tr("任务已完成", "Task Completed")
            CodexNotificationPolicy.TurnOutcome.Failed -> tr("任务执行失败", "Task Failed")
            CodexNotificationPolicy.TurnOutcome.Interrupted -> tr("任务已中断", "Task Interrupted")
        }
        val title = if (alert.threadTitle.isNotBlank()) "$titlePrefix · ${alert.threadTitle}" else titlePrefix

        val stats = buildList {
            if (alert.durationMs > 0L) add(CodexNotificationPolicy.formatDurationShort(alert.durationMs))
            if (alert.changedFilesCount > 0) {
                val diffPart = if (alert.addedLines > 0 || alert.removedLines > 0) {
                    " (+${alert.addedLines} -${alert.removedLines})"
                } else {
                    ""
                }
                add(tr("${alert.changedFilesCount} 个文件改动$diffPart", "${alert.changedFilesCount} file(s)$diffPart"))
            }
        }.joinToString(" · ")

        val body = when (alert.outcome) {
            CodexNotificationPolicy.TurnOutcome.Failed ->
                alert.errorMessage?.takeIf { it.isNotBlank() }
                    ?: tr("请打开对话查看详细错误并重试", "Open conversation to inspect error and retry")

            CodexNotificationPolicy.TurnOutcome.Interrupted ->
                stats.ifBlank { tr("当前轮次已停止，可随时继续发送指令", "Turn stopped; send a follow-up anytime") }

            CodexNotificationPolicy.TurnOutcome.Completed -> {
                val excerpt = alert.summaryExcerpt?.trim().orEmpty()
                when {
                    stats.isNotBlank() && excerpt.isNotBlank() -> "$stats\n$excerpt"
                    excerpt.isNotBlank() -> excerpt
                    stats.isNotBlank() -> stats
                    else -> tr("点击查看 Codex 回复与代码改动", "Tap to view reply and changes")
                }
            }
        }

        val builder = NotificationCompat.Builder(context, CodexNotificationPolicy.CHANNEL_TURN_RESULTS)
            .setSmallIcon(CodexEngineController.smallIconResId)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
        if (openPending != null) builder.setContentIntent(openPending)

        runCatching { NotificationManagerCompat.from(context).notify(notifId, builder.build()) }
    }

    /** Posts an engine disconnect alert with one-tap Reconnect action. */
    fun postEngineDisconnectedAlert(context: Context, reason: String) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val openPending = buildDeepLinkPendingIntent(
            context = context,
            requestCode = CodexNotificationPolicy.ID_ENGINE_DISCONNECTED * 10 + 1,
            deepLink = CodexNotificationPolicy.DeepLink(route = CodexNotificationPolicy.TargetRoute.Runtime),
        )
        val reconnectPi = PendingIntent.getService(
            context,
            CodexNotificationPolicy.ID_ENGINE_DISCONNECTED * 10 + 2,
            Intent(context, CodexEngineService::class.java).setAction(CodexEngineLifecyclePolicy.ACTION_RECONNECT_ENGINE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = reason.ifBlank {
            tr("本地 Codex App Server 连接已断开，点击重连恢复会话", "Local Codex App Server disconnected; tap to reconnect")
        }
        val builder = NotificationCompat.Builder(context, CodexNotificationPolicy.CHANNEL_TURN_RESULTS)
            .setSmallIcon(CodexEngineController.smallIconResId)
            .setContentTitle(tr("Codex 引擎连接中断", "Codex Engine Disconnected"))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
            .addAction(0, tr("立即重连", "Reconnect"), reconnectPi)
        if (openPending != null) builder.setContentIntent(openPending)
        runCatching {
            NotificationManagerCompat.from(context).notify(CodexNotificationPolicy.ID_ENGINE_DISCONNECTED, builder.build())
        }
    }

    fun cancelEngineDisconnectedAlert(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(CodexNotificationPolicy.ID_ENGINE_DISCONNECTED)
        }
    }

    /** Posts a Sub-Agent or Background PTY Terminal alert with exact deep link. */
    fun postBackgroundTaskAlert(context: Context, alert: CodexNotificationPolicy.BackgroundTaskAlert) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = CodexNotificationPolicy.backgroundTaskNotificationId(alert.key)
        val openPending = buildDeepLinkPendingIntent(context, notifId * 10 + 1, alert.deepLink)
        val builder = NotificationCompat.Builder(context, CodexNotificationPolicy.CHANNEL_BACKGROUND_TASKS)
            .setSmallIcon(CodexEngineController.smallIconResId)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setPriority(if (alert.isError) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
        if (openPending != null) builder.setContentIntent(openPending)
        runCatching { NotificationManagerCompat.from(context).notify(notifId, builder.build()) }
    }

    fun buildDeepLinkPendingIntent(
        context: Context,
        requestCode: Int,
        deepLink: CodexNotificationPolicy.DeepLink,
    ): PendingIntent? {
        val cls = CodexEngineController.launchActivityClass ?: return null
        val intent = Intent(context, cls).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(CodexNotificationPolicy.EXTRA_DEEP_LINK_ROUTE, deepLink.route.wireValue)
            deepLink.threadId?.let { putExtra(CodexNotificationPolicy.EXTRA_DEEP_LINK_THREAD_ID, it) }
            deepLink.requestId?.let { putExtra(CodexNotificationPolicy.EXTRA_DEEP_LINK_REQUEST_ID, it) }
            deepLink.terminalTabId?.let { putExtra(CodexNotificationPolicy.EXTRA_DEEP_LINK_TERMINAL_TAB_ID, it) }
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
