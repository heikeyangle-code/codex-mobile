package app.codex

import android.app.Application
import app.codex.core.i18n.CodexLocale
import app.codex.core.render.CodexMemoryTrimmer
import app.codex.core.render.CodexRenderRuntime
import app.codex.core.runtime.CrashStore
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.terminal.CodexEngineController
import app.codex.core.terminal.CodexEngineService
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.theme.CodexThemeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Application entry point for Codex for Android.
 *
 * Cold-startup hard invariant: performs ZERO Chromium/WebView initialization here;
 * offscreen Mermaid/MathJax WebViews are lazily initialized only when first needed
 * by `:core-render`.
 */
class CodexApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        CodexLocale.init(this)
        CodexThemeStore.init(this)
        RuntimePreferences.init(this)
        CrashStore.installUncaughtExceptionHandler(
            context = this,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
        )
        CodexRenderRuntime.init(this)
        CodexEngineController.launchActivityClass = MainActivity::class.java
        CodexEngineController.smallIconResId = R.drawable.ic_stat_codex
        CodexEngineController.onStopRequested = {
            CoroutineScope(Dispatchers.IO).launch { CodexAppServerHost.shared.stop() }
        }
        CodexEngineService.ensureChannel(this)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        CodexMemoryTrimmer.onTrimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        CodexMemoryTrimmer.onLowMemory()
    }
}
