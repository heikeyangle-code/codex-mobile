package app.codex.core.render

import android.app.Application
import android.content.Context

/**
 * Lightweight Application reference holder for lazy offscreen WebView renderers
 * (`MermaidRenderEngine`, `MathRenderEngine`).
 *
 * Calling [init] stores only the reference — it performs ZERO WebView or Chromium
 * initialization at cold start.
 */
object CodexRenderRuntime {
    @Volatile
    private var app: Application? = null

    fun init(application: Application) {
        app = application
    }

    fun applicationOrNull(): Application? = app

    fun requireContext(): Context =
        requireNotNull(app) { "CodexRenderRuntime.init(application) must be called before rendering WebView blocks" }
}
