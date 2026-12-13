package app.codex.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.ProvideCodexLocale
import app.codex.core.render.LocalRenderStyle
import app.codex.core.render.RenderStyle
import app.codex.core.render.RenderSyntaxPalette
import app.codex.core.terminal.LocalTerminalStyle
import app.codex.core.terminal.TerminalStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Light / dark display mode for Codex for Android.
 */
enum class CodexColorMode(val tag: String) {
    System("system"),
    Light("light"),
    Dark("dark");

    companion object {
        fun fromTag(raw: String?): CodexColorMode =
            entries.firstOrNull { it.tag.equals(raw?.trim(), ignoreCase = true) } ?: System
    }
}

/**
 * Official Codex theme presets aligned 1:1 with upstream `openai/codex` `[tui] theme`
 * identifiers (`codex-rs/tui/src/render/model_themes.rs` + standard developer presets).
 */
enum class CodexThemePreset(
    val configName: String,
    val displayName: String,
    val accentDark: Color,
    val accentLight: Color,
    val darkBg: Color = Color(0xFF0B0C0F),
    val darkSurface: Color = Color(0xFF12141A),
    val darkSurfaceRaised: Color = Color(0xFF191C24),
    val lightBg: Color = Color(0xFFFFFFFF),
    val lightSurface: Color = Color(0xFFF6F7F9),
    val lightSurfaceRaised: Color = Color(0xFFEDEFF4),
) {
    Codex(
        configName = "codex",
        displayName = "Codex",
        accentDark = Color(0xFF7A9DFF),
        accentLight = Color(0xFF3941FF),
    ),
    Ada(
        configName = "ada",
        displayName = "Ada",
        accentDark = Color(0xFF6EE7B7),
        accentLight = Color(0xFF059669),
    ),
    Babbage(
        configName = "babbage",
        displayName = "Babbage",
        accentDark = Color(0xFFFBBF24),
        accentLight = Color(0xFFB45309),
    ),
    Curie(
        configName = "curie",
        displayName = "Curie",
        accentDark = Color(0xFF38BDF8),
        accentLight = Color(0xFF0284C7),
    ),
    Cushman(
        configName = "cushman",
        displayName = "Cushman",
        accentDark = Color(0xFFA5B4FC),
        accentLight = Color(0xFF4F46E5),
    ),
    Dali(
        configName = "dali",
        displayName = "Dali",
        accentDark = Color(0xFFFB7185),
        accentLight = Color(0xFFE11D48),
    ),
    Davinci(
        configName = "davinci",
        displayName = "Davinci",
        accentDark = Color(0xFFC084FC),
        accentLight = Color(0xFF7C3AED),
    ),
    GitHub(
        configName = "github",
        displayName = "GitHub",
        accentDark = Color(0xFF58A6FF),
        accentLight = Color(0xFF0969DA),
        darkBg = Color(0xFF0D1117),
        darkSurface = Color(0xFF161B22),
        darkSurfaceRaised = Color(0xFF21262D),
    ),
    CatppuccinMocha(
        configName = "catppuccin-mocha",
        displayName = "Catppuccin Mocha",
        accentDark = Color(0xFF89B4FA),
        accentLight = Color(0xFF1E66F5),
        darkBg = Color(0xFF1E1E2E),
        darkSurface = Color(0xFF242438),
        darkSurfaceRaised = Color(0xFF313244),
    ),
    Nord(
        configName = "nord",
        displayName = "Nord",
        accentDark = Color(0xFF88C0D0),
        accentLight = Color(0xFF5E81AC),
        darkBg = Color(0xFF242933),
        darkSurface = Color(0xFF2E3440),
        darkSurfaceRaised = Color(0xFF3B4252),
    ),
    Dracula(
        configName = "dracula",
        displayName = "Dracula",
        accentDark = Color(0xFFBD93F9),
        accentLight = Color(0xFF6D28D9),
        darkBg = Color(0xFF1E1F29),
        darkSurface = Color(0xFF282A36),
        darkSurfaceRaised = Color(0xFF343746),
    );

    companion object {
        fun fromConfigName(raw: String?): CodexThemePreset {
            val clean = raw?.trim()?.lowercase() ?: return Codex
            return entries.firstOrNull { it.configName == clean } ?: Codex
        }
    }
}

/**
 * Editorial, restrained semantic color palette for Codex for Android.
 * Deliberately eliminates default Material 3 lavender/violet `surfaceTint` pollution.
 */
@Immutable
data class CodexPalette(
    val isDark: Boolean,
    val preset: CodexThemePreset,
    val bg: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val surfaceMuted: Color,
    val border: Color,
    val borderStrong: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val reasoning: Color,
    val reasoningSoft: Color,
    val codeBg: Color,
) {
    fun toRenderStyle(): RenderStyle = if (isDark) {
        RenderStyle(
            isDark = true,
            textPrimary = ink,
            textSecondary = inkSecondary,
            textMuted = inkMuted,
            accent = accent,
            link = accent,
            surface = surface,
            surfaceElevated = surfaceRaised,
            surfaceCode = codeBg,
            border = border,
            blockquoteBar = borderStrong,
            diffAddedBg = Color(0x262EA043),
            diffAddedFg = Color(0xFF6FDD8B),
            diffRemovedBg = Color(0x26F85149),
            diffRemovedFg = Color(0xFFFF8E88),
            diffHunkBg = accent.copy(alpha = 0.14f),
            diffHunkFg = accent,
            syntax = RenderSyntaxPalette(
                plain = ink,
                keyword = Color(0xFFFF7B72),
                string = Color(0xFFA5D6FF),
                comment = inkMuted,
                number = Color(0xFF79C0FF),
                type = Color(0xFFFFA657),
                function = Color(0xFFD2A8FF),
                operator = Color(0xFFFF7B72),
                punctuation = inkSecondary,
                property = Color(0xFF79C0FF),
                constant = Color(0xFF79C0FF),
            ),
        )
    } else {
        RenderStyle(
            isDark = false,
            textPrimary = ink,
            textSecondary = inkSecondary,
            textMuted = inkMuted,
            accent = accent,
            link = accent,
            surface = surface,
            surfaceElevated = surfaceRaised,
            surfaceCode = codeBg,
            border = border,
            blockquoteBar = borderStrong,
            diffAddedBg = Color(0x2216A34A),
            diffAddedFg = Color(0xFF15803D),
            diffRemovedBg = Color(0x22DC2626),
            diffRemovedFg = Color(0xFFB91C1C),
            diffHunkBg = accent.copy(alpha = 0.12f),
            diffHunkFg = accent,
            syntax = RenderSyntaxPalette(
                plain = ink,
                keyword = Color(0xFFCF222E),
                string = Color(0xFF0A3069),
                comment = inkMuted,
                number = Color(0xFF0550AE),
                type = Color(0xFF953800),
                function = Color(0xFF8250DF),
                operator = Color(0xFFCF222E),
                punctuation = inkSecondary,
                property = Color(0xFF0550AE),
                constant = Color(0xFF0550AE),
            ),
        )
    }

    fun toTerminalStyle(): TerminalStyle = if (isDark) {
        TerminalStyle(
            background = codeBg,
            foreground = ink,
            cursor = accent,
            keyBarBackground = surface,
            keyBackground = surfaceRaised,
            keyActiveBackground = accent.copy(alpha = 0.28f),
            keyForeground = ink,
            border = border,
            ansiColors = TerminalStyle.DEFAULT_DARK_ANSI,
        )
    } else {
        TerminalStyle(
            background = codeBg,
            foreground = ink,
            cursor = accent,
            keyBarBackground = surface,
            keyBackground = bg,
            keyActiveBackground = accent.copy(alpha = 0.18f),
            keyForeground = ink,
            border = border,
            ansiColors = intArrayOf(
                Color(0xFF1F2328).toArgb(), Color(0xFFCF222E).toArgb(), Color(0xFF116329).toArgb(), Color(0xFF9A6700).toArgb(),
                Color(0xFF0969DA).toArgb(), Color(0xFF8250DF).toArgb(), Color(0xFF1B7C83).toArgb(), Color(0xFF57606A).toArgb(),
                Color(0xFF6E7781).toArgb(), Color(0xFFA40E26).toArgb(), Color(0xFF1A7F37).toArgb(), Color(0xFFBF8700).toArgb(),
                Color(0xFF218BFF).toArgb(), Color(0xFFA475F9).toArgb(), Color(0xFF3192AA).toArgb(), Color(0xFF24292F).toArgb(),
            ),
        )
    }

    fun toMaterialColorScheme(): ColorScheme = if (isDark) {
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accentSoft,
            onPrimaryContainer = ink,
            secondary = inkSecondary,
            onSecondary = bg,
            secondaryContainer = surfaceRaised,
            onSecondaryContainer = ink,
            background = bg,
            onBackground = ink,
            surface = surface,
            onSurface = ink,
            surfaceVariant = surfaceRaised,
            onSurfaceVariant = inkSecondary,
            surfaceContainerLowest = bg,
            surfaceContainerLow = surface,
            surfaceContainer = surface,
            surfaceContainerHigh = surfaceRaised,
            surfaceContainerHighest = surfaceMuted,
            surfaceTint = Color.Transparent,
            outline = border,
            outlineVariant = border,
            error = danger,
            onError = Color.White,
            errorContainer = dangerSoft,
            onErrorContainer = danger,
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accentSoft,
            onPrimaryContainer = ink,
            secondary = inkSecondary,
            onSecondary = Color.White,
            secondaryContainer = surfaceRaised,
            onSecondaryContainer = ink,
            background = bg,
            onBackground = ink,
            surface = surface,
            onSurface = ink,
            surfaceVariant = surfaceRaised,
            onSurfaceVariant = inkSecondary,
            surfaceContainerLowest = bg,
            surfaceContainerLow = surface,
            surfaceContainer = surface,
            surfaceContainerHigh = surfaceRaised,
            surfaceContainerHighest = surfaceMuted,
            surfaceTint = Color.Transparent,
            outline = border,
            outlineVariant = border,
            error = danger,
            onError = Color.White,
            errorContainer = dangerSoft,
            onErrorContainer = danger,
        )
    }

    companion object {
        fun resolve(preset: CodexThemePreset, isDark: Boolean): CodexPalette = if (isDark) {
            CodexPalette(
                isDark = true,
                preset = preset,
                bg = preset.darkBg,
                surface = preset.darkSurface,
                surfaceRaised = preset.darkSurfaceRaised,
                surfaceMuted = Color(0xFF232734),
                border = Color(0xFF272C38),
                borderStrong = Color(0xFF3A4154),
                ink = Color(0xFFF2F4F8),
                inkSecondary = Color(0xFFA3ADBE),
                inkMuted = Color(0xFF707B8F),
                accent = preset.accentDark,
                accentSoft = preset.accentDark.copy(alpha = 0.16f),
                onAccent = Color(0xFF0A0D14),
                success = Color(0xFF4ADE80),
                successSoft = Color(0xFF4ADE80).copy(alpha = 0.14f),
                warning = Color(0xFFFBBF24),
                warningSoft = Color(0xFFFBBF24).copy(alpha = 0.16f),
                danger = Color(0xFFF87171),
                dangerSoft = Color(0xFFF87171).copy(alpha = 0.16f),
                reasoning = Color(0xFF94A3B8),
                reasoningSoft = Color(0xFF171A22),
                codeBg = Color(0xFF08090C),
            )
        } else {
            CodexPalette(
                isDark = false,
                preset = preset,
                bg = preset.lightBg,
                surface = preset.lightSurface,
                surfaceRaised = preset.lightSurfaceRaised,
                surfaceMuted = Color(0xFFE4E7EF),
                border = Color(0xFFE2E6EE),
                borderStrong = Color(0xFFC5CCD9),
                ink = Color(0xFF0D0F14),
                inkSecondary = Color(0xFF4B5565),
                inkMuted = Color(0xFF798496),
                accent = preset.accentLight,
                accentSoft = preset.accentLight.copy(alpha = 0.11f),
                onAccent = Color.White,
                success = Color(0xFF15803D),
                successSoft = Color(0xFF16A34A).copy(alpha = 0.12f),
                warning = Color(0xFFB45309),
                warningSoft = Color(0xFFD97706).copy(alpha = 0.12f),
                danger = Color(0xFFDC2626),
                dangerSoft = Color(0xFFDC2626).copy(alpha = 0.11f),
                reasoning = Color(0xFF475569),
                reasoningSoft = Color(0xFFF2F4F8),
                codeBg = Color(0xFFF4F6FA),
            )
        }
    }
}

/**
 * Zero-restart reactive theme preference store.
 */
object CodexThemeStore {
    private const val PREFS_NAME = "codex_theme"
    private const val KEY_COLOR_MODE = "color_mode"
    private const val KEY_PRESET = "preset"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _colorMode = MutableStateFlow(CodexColorMode.System)
    val colorMode: StateFlow<CodexColorMode> = _colorMode.asStateFlow()

    private val _preset = MutableStateFlow(CodexThemePreset.Codex)
    val preset: StateFlow<CodexThemePreset> = _preset.asStateFlow()

    var currentColorModeState: CodexColorMode by mutableStateOf(CodexColorMode.System)
        private set

    var currentPresetState: CodexThemePreset by mutableStateOf(CodexThemePreset.Codex)
        private set

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val mode = CodexColorMode.fromTag(sp.getString(KEY_COLOR_MODE, null))
        val preset = CodexThemePreset.fromConfigName(sp.getString(KEY_PRESET, null))
        currentColorModeState = mode
        _colorMode.value = mode
        currentPresetState = preset
        _preset.value = preset
    }

    fun setColorMode(mode: CodexColorMode) {
        currentColorModeState = mode
        _colorMode.value = mode
        prefs?.edit()?.putString(KEY_COLOR_MODE, mode.tag)?.apply()
    }

    fun setPreset(preset: CodexThemePreset) {
        currentPresetState = preset
        _preset.value = preset
        prefs?.edit()?.putString(KEY_PRESET, preset.configName)?.apply()
    }
}

val LocalCodexPalette = compositionLocalOf {
    CodexPalette.resolve(CodexThemePreset.Codex, isDark = true)
}

private val CodexTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.25).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.1).sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    ),
)

private val CodexShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun CodexTheme(
    colorMode: CodexColorMode = CodexThemeStore.currentColorModeState,
    preset: CodexThemePreset = CodexThemeStore.currentPresetState,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (colorMode) {
        CodexColorMode.System -> systemDark
        CodexColorMode.Light -> false
        CodexColorMode.Dark -> true
    }
    val palette = remember(preset, isDark) { CodexPalette.resolve(preset, isDark) }
    val renderStyle = remember(palette) { palette.toRenderStyle() }
    val terminalStyle = remember(palette) { palette.toTerminalStyle() }
    val materialScheme = remember(palette) { palette.toMaterialColorScheme() }

    ProvideCodexLocale {
        CompositionLocalProvider(
            LocalCodexPalette provides palette,
            LocalRenderStyle provides renderStyle,
            LocalTerminalStyle provides terminalStyle,
        ) {
            MaterialTheme(
                colorScheme = materialScheme,
                typography = CodexTypography,
                shapes = CodexShapes,
                content = content,
            )
        }
    }
}
