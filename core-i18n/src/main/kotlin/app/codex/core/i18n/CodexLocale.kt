package app.codex.core.i18n

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * User-selectable display language for Codex for Android.
 */
enum class CodexLanguage(val tag: String, val nativeLabel: String) {
    System("system", "System"),
    English("en", "English"),
    SimplifiedChinese("zh-CN", "简体中文"); // i18n-ok

    companion object {
        fun fromTag(tag: String?): CodexLanguage = when (tag?.trim()) {
            "en" -> English
            "zh", "zh-CN", "zh-Hans" -> SimplifiedChinese
            else -> System
        }
    }
}

/**
 * Zero-restart reactive bilingual locale controller for Codex for Android.
 *
 * Keeps both Compose composables (`LocalCodexLanguage` / `tr()` / `codexString()`)
 * and non-Compose callers (Foreground Service notifications, error formatters,
 * runtime diagnostics) strictly synchronized across EN and ZH-CN without
 * recreating Activities or interrupting active Codex sessions.
 */
object CodexLocale {
    private const val PREFS_NAME = "codex_locale"
    private const val KEY_LANGUAGE = "language"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _language = MutableStateFlow(CodexLanguage.System)
    val language: StateFlow<CodexLanguage> = _language.asStateFlow()

    /** Compose-observable reactive state backing zero-restart language switching. */
    var currentLanguageState: CodexLanguage by mutableStateOf(CodexLanguage.System)
        private set

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val saved = CodexLanguage.fromTag(sp.getString(KEY_LANGUAGE, null))
        applyInternal(saved, persist = false)
    }

    fun setLanguage(language: CodexLanguage) {
        applyInternal(language, persist = true)
    }

    fun isChinese(
        selected: CodexLanguage = currentLanguageState,
        systemLocale: Locale = Locale.getDefault(),
    ): Boolean = when (selected) {
        CodexLanguage.SimplifiedChinese -> true
        CodexLanguage.English -> false
        CodexLanguage.System -> systemLocale.language.equals("zh", ignoreCase = true)
    }

    fun resolveJavaLocale(
        selected: CodexLanguage = currentLanguageState,
        systemLocale: Locale = Locale.getDefault(),
    ): Locale = when (selected) {
        CodexLanguage.SimplifiedChinese -> Locale.SIMPLIFIED_CHINESE
        CodexLanguage.English -> Locale.US
        CodexLanguage.System -> if (isChinese(selected, systemLocale)) Locale.SIMPLIFIED_CHINESE else Locale.US
    }

    /**
     * Build a [Context] with localized [Configuration] matching the active [CodexLanguage],
     * used for Android XML `@StringRes` lookups in both UI and Foreground Service notifications.
     */
    fun localizedContext(base: Context, selected: CodexLanguage = currentLanguageState): Context {
        val target = resolveJavaLocale(selected)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(target))
        return base.createConfigurationContext(config)
    }

    fun string(context: Context, @StringRes resId: Int, vararg args: Any): String {
        val res = localizedContext(context).resources
        return if (args.isEmpty()) res.getString(resId) else res.getString(resId, *args)
    }

    private fun applyInternal(target: CodexLanguage, persist: Boolean) {
        currentLanguageState = target
        _language.value = target
        if (persist) {
            prefs?.edit()?.putString(KEY_LANGUAGE, target.tag)?.apply()
        }
    }
}

val LocalCodexLanguage = compositionLocalOf { CodexLanguage.System }

@Composable
fun ProvideCodexLocale(content: @Composable () -> Unit) {
    val active = CodexLocale.currentLanguageState
    CompositionLocalProvider(LocalCodexLanguage provides active) {
        content()
    }
}

/**
 * Concise bilingual helper for Compose & non-Compose code.
 * Reads Compose-observable [CodexLocale.currentLanguageState] so UI recomposes immediately
 * when the user switches language.
 */
fun tr(zh: String, en: String): String =
    if (CodexLocale.isChinese()) zh else en

/**
 * Reactive XML string resource lookup that respects zero-restart [CodexLocale] overrides.
 */
@Composable
@ReadOnlyComposable
fun codexString(@StringRes resId: Int): String {
    val lang = LocalCodexLanguage.current
    val ctx = LocalContext.current
    return CodexLocale.localizedContext(ctx, lang).resources.getString(resId)
}

@Composable
@ReadOnlyComposable
fun codexString(@StringRes resId: Int, vararg args: Any): String {
    val lang = LocalCodexLanguage.current
    val ctx = LocalContext.current
    return CodexLocale.localizedContext(ctx, lang).resources.getString(resId, *args)
}
