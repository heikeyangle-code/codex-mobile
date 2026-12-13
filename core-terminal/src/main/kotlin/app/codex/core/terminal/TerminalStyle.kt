package app.codex.core.terminal

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TextStyle

/**
 * Pure-data visual palette injected into `:core-terminal` by `CodexTheme`.
 */
@Immutable
data class TerminalStyle(
    val background: Color = Color(0xFF0C0E12),
    val foreground: Color = Color(0xFFE6EDF3),
    val cursor: Color = Color(0xFF58A6FF),
    val keyBarBackground: Color = Color(0xFF141820),
    val keyBackground: Color = Color(0xFF1E2430),
    val keyActiveBackground: Color = Color(0xFF2B4C7E),
    val keyForeground: Color = Color(0xFFE6EDF3),
    val border: Color = Color(0xFF283040),
    val ansiColors: IntArray = DEFAULT_DARK_ANSI,
) {
    fun applyTo(emulator: TerminalEmulator?) {
        val colors = emulator?.mColors?.mCurrentColors ?: return
        val limit = minOf(ansiColors.size, 16)
        for (i in 0 until limit) {
            colors[i] = ansiColors[i]
        }
        colors[TextStyle.COLOR_INDEX_FOREGROUND] = foreground.toArgb()
        colors[TextStyle.COLOR_INDEX_BACKGROUND] = background.toArgb()
        colors[TextStyle.COLOR_INDEX_CURSOR] = cursor.toArgb()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TerminalStyle) return false
        return background == other.background &&
            foreground == other.foreground &&
            cursor == other.cursor &&
            keyBarBackground == other.keyBarBackground &&
            keyBackground == other.keyBackground &&
            keyActiveBackground == other.keyActiveBackground &&
            keyForeground == other.keyForeground &&
            border == other.border &&
            ansiColors.contentEquals(other.ansiColors)
    }

    override fun hashCode(): Int {
        var result = background.hashCode()
        result = 31 * result + foreground.hashCode()
        result = 31 * result + cursor.hashCode()
        result = 31 * result + keyBarBackground.hashCode()
        result = 31 * result + keyBackground.hashCode()
        result = 31 * result + keyActiveBackground.hashCode()
        result = 31 * result + keyForeground.hashCode()
        result = 31 * result + border.hashCode()
        result = 31 * result + ansiColors.contentHashCode()
        return result
    }

    companion object {
        val DEFAULT_DARK_ANSI: IntArray = intArrayOf(
            0xFF1C2128.toInt(), 0xFFFF7B72.toInt(), 0xFF56D364.toInt(), 0xFFE3B341.toInt(),
            0xFF58A6FF.toInt(), 0xFFBC8CFF.toInt(), 0xFF39C5CF.toInt(), 0xFFB1BAC4.toInt(),
            0xFF6E7681.toInt(), 0xFFFFA198.toInt(), 0xFF7EE787.toInt(), 0xFFF2CC60.toInt(),
            0xFF79C0FF.toInt(), 0xFFD2A8FF.toInt(), 0xFF56D4DD.toInt(), 0xFFF0F6FC.toInt(),
        )
    }
}

val LocalTerminalStyle = compositionLocalOf { TerminalStyle() }
