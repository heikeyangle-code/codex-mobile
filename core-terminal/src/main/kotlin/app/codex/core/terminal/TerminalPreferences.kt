package app.codex.core.terminal

import android.content.Context

object TerminalPreferences {
    const val PREFS_NAME = "codex-terminal"
    const val KEY_FONT_SP = "terminal.fontSizeSp"
    const val MIN_FONT_SP = 9f
    const val MAX_FONT_SP = 22f
    const val DEFAULT_FONT_SP = 13f

    fun readFontSize(context: Context): Float {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return sp.getFloat(KEY_FONT_SP, DEFAULT_FONT_SP).coerceIn(MIN_FONT_SP, MAX_FONT_SP)
    }

    fun saveFontSize(context: Context, sizeSp: Float) {
        val clamped = sizeSp.coerceIn(MIN_FONT_SP, MAX_FONT_SP)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_FONT_SP, clamped)
            .apply()
    }
}
