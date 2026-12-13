package app.codex.core.terminal

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlin.math.roundToInt

/**
 * Hardware-accelerated 60fps native Termux `TerminalView` + extra-key bar.
 * Theme colors are injected exclusively through [LocalTerminalStyle].
 */
@Composable
fun TerminalPane(
    tab: CodexTerminalManager.Tab?,
    modifier: Modifier = Modifier,
    style: TerminalStyle = LocalTerminalStyle.current,
    typeface: Typeface = Typeface.MONOSPACE,
) {
    val context = LocalContext.current
    val fontSizeSp = CodexTerminalManager.fontSizeSp
    var ctrlActive by remember { mutableStateOf(false) }
    var altActive by remember { mutableStateOf(false) }
    var viewRef by remember { mutableStateOf<TerminalView?>(null) }

    LaunchedEffect(style) {
        CodexTerminalManager.applyStyle(style)
    }

    DisposableEffect(Unit) {
        onDispose {
            CodexTerminalManager.attachView(null, style)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(style.background),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (tab != null) {
                val client = remember(context, tab.id) {
                    object : TerminalViewClient {
                        override fun onScale(scale: Float): Float {
                            val next = (CodexTerminalManager.fontSizeSp * scale)
                                .coerceIn(TerminalPreferences.MIN_FONT_SP, TerminalPreferences.MAX_FONT_SP)
                            CodexTerminalManager.setFontSize(context, next, showToast = false)
                            return 1.0f
                        }

                        override fun onSingleTapUp(e: MotionEvent?) {
                            val v = viewRef ?: return
                            v.requestFocus()
                            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                        }

                        override fun shouldBackButtonBeMappedToEscape(): Boolean = false
                        override fun shouldEnforceCharBasedInput(): Boolean = true
                        override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
                        override fun isTerminalViewSelected(): Boolean = true
                        override fun copyModeChanged(copyMode: Boolean) = Unit
                        override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean = false
                        override fun onKeyUp(keyCode: Int, e: KeyEvent?): Boolean = false
                        override fun onLongPress(event: MotionEvent?): Boolean = false
                        override fun readControlKey(): Boolean {
                            val was = ctrlActive
                            if (was) ctrlActive = false
                            return was
                        }
                        override fun readAltKey(): Boolean {
                            val was = altActive
                            if (was) altActive = false
                            return was
                        }
                        override fun readShiftKey(): Boolean = false
                        override fun readFnKey(): Boolean = false
                        override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean = false
                        override fun onEmulatorSet() {
                            style.applyTo(tab.session.emulator)
                        }
                        override fun logError(tag: String?, message: String?) = Unit
                        override fun logWarn(tag: String?, message: String?) = Unit
                        override fun logInfo(tag: String?, message: String?) = Unit
                        override fun logDebug(tag: String?, message: String?) = Unit
                        override fun logVerbose(tag: String?, message: String?) = Unit
                        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
                        override fun logStackTrace(tag: String?, e: Exception?) = Unit
                    }
                }

                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        TerminalView(ctx, null).apply {
                            isFocusable = true
                            isFocusableInTouchMode = true
                            setBackgroundColor(style.background.toArgb())
                            setTypeface(typeface)
                            setTextSize(spToPx(ctx, fontSizeSp))
                            setTerminalViewClient(client)
                            attachSession(tab.session)
                            viewRef = this
                            CodexTerminalManager.attachView(this, style)
                        }
                    },
                    update = { view ->
                        view.setBackgroundColor(style.background.toArgb())
                        view.setTypeface(typeface)
                        view.setTextSize(spToPx(view.context, fontSizeSp))
                        view.setTerminalViewClient(client)
                        if (view.currentSession !== tab.session) {
                            view.attachSession(tab.session)
                        }
                        viewRef = view
                        CodexTerminalManager.attachView(view, style)
                    },
                )
            }
        }

        TerminalKeyBar(
            ctrlActive = ctrlActive,
            altActive = altActive,
            onToggleCtrl = { ctrlActive = !ctrlActive },
            onToggleAlt = { altActive = !altActive },
            onSendSequence = { seq -> CodexTerminalManager.sendText(seq) },
            style = style,
        )
    }
}

private fun spToPx(context: Context, sp: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)
        .roundToInt()
        .coerceAtLeast(16)
