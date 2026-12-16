package app.codex.runtime

import android.app.Activity
import android.app.Application
import android.os.Bundle
import app.codex.core.terminal.CodexNotificationPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight process-level foreground & active-surface tracker registered once in
 * `CodexApplication.onCreate()` (zero WebView/Compose cold-start cost).
 *
 * Powers two critical guarantees:
 *  1. Exact foreground suppression in [CodexNotificationBridge] — never spams heads-up banners
 *     when the user is actively viewing the exact target thread in the foreground.
 *  2. Zero-delay background-to-foreground recovery — triggers `CodexAppServerHost.onAppForegrounded`
 *     and routes notification deep links cleanly to the target thread / request / terminal tab.
 */
object CodexForegroundTracker {

    private val registered = AtomicBoolean(false)
    private val startedCount = AtomicInteger(0)

    private val _isAppInForeground = MutableStateFlow(false)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _viewingChatStage = MutableStateFlow(true)
    val viewingChatStage: StateFlow<Boolean> = _viewingChatStage.asStateFlow()

    private val _visibleThreadId = MutableStateFlow<String?>(null)
    val visibleThreadId: StateFlow<String?> = _visibleThreadId.asStateFlow()

    private val _pendingDeepLink = MutableStateFlow<CodexNotificationPolicy.DeepLink?>(null)
    val pendingDeepLink: StateFlow<CodexNotificationPolicy.DeepLink?> = _pendingDeepLink.asStateFlow()

    @Volatile
    var onReturnedToForeground: (() -> Unit)? = null

    fun install(application: Application) {
        if (!registered.compareAndSet(false, true)) return
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    val prev = startedCount.getAndIncrement()
                    if (prev == 0) {
                        _isAppInForeground.value = true
                        onReturnedToForeground?.invoke()
                    }
                }

                override fun onActivityStopped(activity: Activity) {
                    val next = startedCount.decrementAndGet().coerceAtLeast(0)
                    if (next == 0) {
                        startedCount.set(0)
                        _isAppInForeground.value = false
                    }
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    fun updateActiveSurface(viewingChatStage: Boolean, visibleThreadId: String?) {
        _viewingChatStage.value = viewingChatStage
        _visibleThreadId.value = visibleThreadId
    }

    fun dispatchDeepLink(link: CodexNotificationPolicy.DeepLink) {
        _pendingDeepLink.value = link
    }

    fun consumeDeepLink(): CodexNotificationPolicy.DeepLink? {
        val current = _pendingDeepLink.value
        if (current != null) _pendingDeepLink.value = null
        return current
    }
}
