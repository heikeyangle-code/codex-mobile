package app.codex.core.terminal

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.codex.core.i18n.tr
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlin.math.roundToInt

private class TerminalViewHolder(
    var view: TerminalView? = null,
    var appliedClient: TerminalViewClient? = null,
    var appliedTextSizePx: Int = -1,
    var appliedTypeface: Typeface? = null,
)

/**
 * Hardware-accelerated 60fps native Termux `TerminalView` + extra-key bar.
 * Theme colors are injected exclusively through [LocalTerminalStyle].
 *
 * Strictly binds [TerminalViewClient] BEFORE `setTypeface` / `setTextSize` / `attachSession`
 * because Termux's `TerminalView.setTextSize()` invokes `updateSize()` which dereferences `mClient`.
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
    val spawning = CodexTerminalManager.spawning
    val lastError = CodexTerminalManager.lastError
    var ctrlActive by remember { mutableStateOf(false) }
    var altActive by remember { mutableStateOf(false) }
    val holder = remember { TerminalViewHolder() }

    LaunchedEffect(style) {
        CodexTerminalManager.applyStyle(style)
    }

    DisposableEffect(Unit) {
        onDispose {
            holder.view = null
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
            contentAlignment = Alignment.Center,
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
                            val v = holder.view ?: return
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
                            runCatching { style.applyTo(tab.session.emulator) }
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
                        val textPx = spToPx(ctx, fontSizeSp)
                        TerminalView(ctx, null).apply {
                            isFocusable = true
                            isFocusableInTouchMode = true
                            setBackgroundColor(style.background.toArgb())
                            // CRITICAL: setTerminalViewClient MUST precede setTypeface / setTextSize / attachSession
                            // to prevent NullPointerException inside TerminalView.updateSize().
                            setTerminalViewClient(client)
                            runCatching { setTypeface(typeface) }
                            runCatching { setTextSize(textPx) }
                            runCatching { attachSession(tab.session) }
                            holder.view = this
                            holder.appliedClient = client
                            holder.appliedTextSizePx = textPx
                            holder.appliedTypeface = typeface
                            CodexTerminalManager.attachView(this, style)
                        }
                    },
                    update = { view ->
                        val textPx = spToPx(view.context, fontSizeSp)
                        view.setBackgroundColor(style.background.toArgb())
                        if (holder.appliedClient !== client) {
                            view.setTerminalViewClient(client)
                            holder.appliedClient = client
                        }
                        if (holder.appliedTypeface !== typeface) {
                            runCatching { view.setTypeface(typeface) }
                            holder.appliedTypeface = typeface
                        }
                        if (holder.appliedTextSizePx != textPx) {
                            runCatching { view.setTextSize(textPx) }
                            holder.appliedTextSizePx = textPx
                        }
                        if (view.currentSession !== tab.session) {
                            runCatching { view.attachSession(tab.session) }
                        }
                        holder.view = view
                        CodexTerminalManager.attachView(view, style)
                    },
                )
            } else if (spawning) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    CircularProgressIndicator(color = style.cursor, strokeWidth = 2.dp)
                    Text(
                        text = tr("正在启动本地终端…", "Starting terminal session…"),
                        color = style.foreground.copy(alpha = 0.78f),
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            } else if (!lastError.isNullOrBlank()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        text = tr("终端启动失败", "Terminal failed to start"),
                        color = style.foreground,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = lastError,
                        color = style.foreground.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(style.keyActiveBackground)
                            .clickable { CodexTerminalManager.createTab(context) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = tr("重试启动终端", "Retry Terminal"),
                            color = style.keyForeground,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        text = tr("暂无活跃终端会话", "No active terminal session"),
                        color = style.foreground.copy(alpha = 0.78f),
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(style.keyActiveBackground)
                            .clickable { CodexTerminalManager.createTab(context) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = tr("新建终端", "New Terminal"),
                            color = style.keyForeground,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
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
