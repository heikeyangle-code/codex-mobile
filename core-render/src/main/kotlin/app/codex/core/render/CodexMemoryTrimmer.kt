package app.codex.core.render

import android.content.ComponentCallbacks2
import app.codex.core.render.rich.TreeParseCache
import app.codex.core.render.rich.svg.MathRenderEngine
import app.codex.core.render.rich.svg.MermaidRenderEngine
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Process-wide memory trimmer coordinating every render cache, AST cache, syntax cache,
 * ANSI cache, rasterized bitmap cache, row-height cache, and offscreen WebView cache so
 * background heap growth never triggers Android LMK kills of the Codex App Server process.
 */
object CodexMemoryTrimmer {
    private val customClearHooks = CopyOnWriteArrayList<() -> Unit>()

    fun registerHook(hook: () -> Unit) {
        customClearHooks.add(hook)
    }

    fun onThreadReplaced() {
        MarkdownDocCache.clear()
        CodeHighlightCache.clear()
        AnsiAnnotatedCache.clear()
        TreeParseCache.clear()
        RichBlockHeightCache.clear()
        RichBitmapCache.clear()
        RowHeightCache.shared.clear()
        customClearHooks.forEach { runCatching { it() } }
    }

    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> {
                onThreadReplaced()
                MermaidRenderEngine.clearCaches()
                MathRenderEngine.clearCaches()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                CodeHighlightCache.clear()
                AnsiAnnotatedCache.clear()
                TreeParseCache.clear()
                RichBitmapCache.clear()
            }
        }
    }

    fun onLowMemory() {
        onThreadReplaced()
        MermaidRenderEngine.clearCaches()
        MathRenderEngine.clearCaches()
    }
}
