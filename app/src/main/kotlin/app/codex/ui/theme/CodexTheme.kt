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
import app.codex.core.render.LocalRenderConfig
import app.codex.core.render.LocalRenderStyle
import app.codex.core.render.RenderConfig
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
 * Concentric continuous-curvature radius scale aligned with Codex Desktop & Android 17.
 */
object CodexRadii {
    val Sheet = 28.dp
    val Dock = 24.dp
    val DockInner = 18.dp
    val Card = 16.dp
    val Panel = 12.dp
    val Code = 10.dp
    val Button = 8.dp
    val Pill = 999.dp
}

/**
 * Official Codex Desktop + `[tui] theme` presets.
 * Default [Codex] uses pure neutral charcoal (`#141414` -> `#181818` -> `#222222` -> `#272727` -> `#343434`)
 * with `#339CFF` accent and zero cold blue-slate or M3 violet tint.
 */
enum class CodexThemePreset(
    val configName: String,
    val displayName: String,
    val accentDark: Color,
    val accentLight: Color,
    val darkUnder: Color = Color(0xFF141414),
    val darkCanvas: Color = Color(0xFF181818),
    val darkWell: Color = Color(0xFF1F1F1F),
    val darkPanel: Color = Color(0xFF222222),
    val darkDock: Color = Color(0xFF272727),
    val darkControl: Color = Color(0xFF2C2C2C),
    val darkElevated: Color = Color(0xFF343434),
    val lightUnder: Color = Color(0xFFF6F6F6),
    val lightCanvas: Color = Color(0xFFFFFFFF),
    val lightWell: Color = Color(0xFFEDEDED),
    val lightPanel: Color = Color(0xFFFAFAFA),
    val opaqueWindows: Boolean = false,
) {
    Codex(
        configName = "codex",
        displayName = "Codex",
        accentDark = Color(0xFF339CFF),
        accentLight = Color(0xFF2C67C5),
    ),
    Linear(
        configName = "linear",
        displayName = "Linear",
        accentDark = Color(0xFF818CF8),
        accentLight = Color(0xFF5E6AD2),
        darkUnder = Color(0xFF101114),
        darkCanvas = Color(0xFF141519),
        darkWell = Color(0xFF1A1C22),
        darkPanel = Color(0xFF1E2027),
        darkDock = Color(0xFF242730),
        darkControl = Color(0xFF2B2F3A),
        darkElevated = Color(0xFF323744),
        opaqueWindows = true,
    ),
    GitHub(
        configName = "github",
        displayName = "GitHub",
        accentDark = Color(0xFF58A6FF),
        accentLight = Color(0xFF0969DA),
        darkUnder = Color(0xFF0A0D12),
        darkCanvas = Color(0xFF0D1117),
        darkWell = Color(0xFF131820),
        darkPanel = Color(0xFF161B22),
        darkDock = Color(0xFF1C222B),
        darkControl = Color(0xFF21262D),
        darkElevated = Color(0xFF2A313C),
    ),
    CatppuccinMocha(
        configName = "catppuccin-mocha",
        displayName = "Catppuccin",
        accentDark = Color(0xFF89B4FA),
        accentLight = Color(0xFF1E66F5),
        darkUnder = Color(0xFF181825),
        darkCanvas = Color(0xFF1E1E2E),
        darkWell = Color(0xFF242436),
        darkPanel = Color(0xFF28283B),
        darkDock = Color(0xFF2E2E42),
        darkControl = Color(0xFF313244),
        darkElevated = Color(0xFF3B3D54),
    ),
    Dracula(
        configName = "dracula",
        displayName = "Dracula",
        accentDark = Color(0xFFBD93F9),
        accentLight = Color(0xFF6D28D9),
        darkUnder = Color(0xFF191A21),
        darkCanvas = Color(0xFF1E1F29),
        darkWell = Color(0xFF242632),
        darkPanel = Color(0xFF282A36),
        darkDock = Color(0xFF2E3040),
        darkControl = Color(0xFF343746),
        darkElevated = Color(0xFF3F4356),
    ),
    Everforest(
        configName = "everforest",
        displayName = "Everforest",
        accentDark = Color(0xFFA7C080),
        accentLight = Color(0xFF5C7A3D),
        darkUnder = Color(0xFF232A2E),
        darkCanvas = Color(0xFF2B3339),
        darkWell = Color(0xFF303940),
        darkPanel = Color(0xFF323C41),
        darkDock = Color(0xFF384348),
        darkControl = Color(0xFF3D484D),
        darkElevated = Color(0xFF475359),
    ),
    Raycast(
        configName = "raycast",
        displayName = "Raycast",
        accentDark = Color(0xFFFF6363),
        accentLight = Color(0xFFDC2626),
        darkUnder = Color(0xFF121212),
        darkCanvas = Color(0xFF171717),
        darkWell = Color(0xFF1E1E1E),
        darkPanel = Color(0xFF222222),
        darkDock = Color(0xFF282828),
        darkControl = Color(0xFF303030),
        darkElevated = Color(0xFF383838),
    ),
    Nord(
        configName = "nord",
        displayName = "Nord",
        accentDark = Color(0xFF88C0D0),
        accentLight = Color(0xFF5E81AC),
        darkUnder = Color(0xFF222731),
        darkCanvas = Color(0xFF272D38),
        darkWell = Color(0xFF2C3340),
        darkPanel = Color(0xFF2E3440),
        darkDock = Color(0xFF353C4A),
        darkControl = Color(0xFF3B4252),
        darkElevated = Color(0xFF434C5E),
    ),
    Matrix(
        configName = "matrix",
        displayName = "Matrix",
        accentDark = Color(0xFF22C55E),
        accentLight = Color(0xFF15803D),
        darkUnder = Color(0xFF0A0F0B),
        darkCanvas = Color(0xFF0E1410),
        darkWell = Color(0xFF141D17),
        darkPanel = Color(0xFF18221B),
        darkDock = Color(0xFF1D2921),
        darkControl = Color(0xFF233228),
        darkElevated = Color(0xFF2A3D30),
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
        accentDark = Color(0xFFAD7BF9),
        accentLight = Color(0xFF7C3AED),
    );

    companion object {
        fun fromConfigName(raw: String?): CodexThemePreset {
            val clean = raw?.trim()?.lowercase() ?: return Codex
            return entries.firstOrNull { it.configName == clean } ?: Codex
        }
    }
}

/**
 * 1:1 Codex Desktop 7-tier surface & semantic color palette mapped onto Compose Material 3 1.5.
 */
@Immutable
data class CodexPalette(
    val isDark: Boolean,
    val preset: CodexThemePreset,
    // 7-tier elevation ladder (L0 -> L5)
    val bgUnder: Color,          // L0: drawer / window under (#141414 dark / #F6F6F6 light)
    val bg: Color,               // L1: main thread canvas (#181818 dark / #FFFFFF light)
    val surfaceWell: Color,      // L1.5: menus & inset wells (#1F1F1F dark / #EDEDED light)
    val surface: Color,          // L2: workbench panels & cards (#222222 dark / #FAFAFA light)
    val surfaceDock: Color,      // L3: floating thumb composer dock (#272727 dark / #F6F6F6 light)
    val surfaceRaised: Color,    // L4: selected toggles & raised pills (#2C2C2C dark / #FFFFFF light)
    val surfaceElevated: Color,  // L5: popovers, approval callouts, modals (#343434 dark / #FFFFFF light)
    val surfaceMuted: Color,     // interactive hover/pressed tint
    // Hairline border ladder (4% / 8% / 15%)
    val borderLight: Color,
    val border: Color,
    val borderStrong: Color,
    // Typography ladder (AAA primary / AA secondary / tertiary)
    val ink: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    // High-restraint monochrome CTA + blue focus/brand accent
    val ctaBg: Color,
    val ctaInk: Color,
    val accent: Color,
    val accentIcon: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val focusRing: Color,
    // Semantic status & Diff tokens (23% dark / 15% light)
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val info: Color,
    val infoSoft: Color,
    val diffAddedFg: Color,
    val diffAddedBg: Color,
    val diffRemovedFg: Color,
    val diffRemovedBg: Color,
    val reasoning: Color,
    val reasoningSoft: Color,
    val codeBg: Color,
    val scrim: Color,
) {
    fun toRenderStyle(renderConfig: app.codex.core.render.RenderConfig = app.codex.core.render.RenderConfig()): RenderStyle {
        val base = if (isDark) {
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
                diffAddedBg = diffAddedBg,
                diffAddedFg = diffAddedFg,
                diffRemovedBg = diffRemovedBg,
                diffRemovedFg = diffRemovedFg,
                diffHunkBg = accent.copy(alpha = 0.14f),
                diffHunkFg = accentIcon,
                infoColor = info,
                successColor = success,
                warningColor = warning,
                dangerColor = danger,
                notePurple = reasoning,
                monoFontFamily = CodexMonoFontFamily,
                syntax = RenderSyntaxPalette(
                    plain = ink,
                    keyword = Color(0xFFFF7B72),
                    string = Color(0xFFA5D6FF),
                    comment = Color(0xFF8B949E),
                    number = Color(0xFF79C0FF),
                    type = Color(0xFFFFA657),
                    function = Color(0xFFD2A8FF),
                    operator = Color(0xFFFF7B72),
                    punctuation = inkSecondary,
                    property = Color(0xFF79C0FF),
                    constant = Color(0xFF79C0FF),
                    diffAdded = diffAddedFg,
                    diffRemoved = diffRemovedFg,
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
                diffAddedBg = diffAddedBg,
                diffAddedFg = diffAddedFg,
                diffRemovedBg = diffRemovedBg,
                diffRemovedFg = diffRemovedFg,
                diffHunkBg = accent.copy(alpha = 0.12f),
                diffHunkFg = accent,
                infoColor = info,
                successColor = success,
                warningColor = warning,
                dangerColor = danger,
                notePurple = reasoning,
                monoFontFamily = CodexMonoFontFamily,
                syntax = RenderSyntaxPalette(
                    plain = ink,
                    keyword = Color(0xFFCF222E),
                    string = Color(0xFF0A3069),
                    comment = Color(0xFF6E7781),
                    number = Color(0xFF0550AE),
                    type = Color(0xFF953800),
                    function = Color(0xFF8250DF),
                    operator = Color(0xFFCF222E),
                    punctuation = inkSecondary,
                    property = Color(0xFF0550AE),
                    constant = Color(0xFF0550AE),
                    diffAdded = diffAddedFg,
                    diffRemoved = diffRemovedFg,
                ),
            )
        }
        return base.withTypography(renderConfig)
    }

    fun toTerminalStyle(): TerminalStyle = if (isDark) {
        TerminalStyle(
            background = bgUnder,
            foreground = ink,
            cursor = accent,
            keyBarBackground = surfaceWell,
            keyBackground = surfaceRaised,
            keyActiveBackground = accent.copy(alpha = 0.28f),
            keyForeground = ink,
            border = border,
            ansiColors = TerminalStyle.DEFAULT_DARK_ANSI,
        )
    } else {
        TerminalStyle(
            background = Color(0xFFF6F6F6),
            foreground = ink,
            cursor = accent,
            keyBarBackground = surfaceWell,
            keyBackground = bg,
            keyActiveBackground = accent.copy(alpha = 0.18f),
            keyForeground = ink,
            border = border,
            ansiColors = intArrayOf(
                Color(0xFF1A1C1F).toArgb(), Color(0xFFBA2623).toArgb(), Color(0xFF00A240).toArgb(), Color(0xFFB45309).toArgb(),
                Color(0xFF2C67C5).toArgb(), Color(0xFF7C3AED).toArgb(), Color(0xFF0F766E).toArgb(), Color(0xFF57606A).toArgb(),
                Color(0xFF6E7781).toArgb(), Color(0xFFDC2626).toArgb(), Color(0xFF16A34A).toArgb(), Color(0xFFD97706).toArgb(),
                Color(0xFF3A83F7).toArgb(), Color(0xFF9333EA).toArgb(), Color(0xFF0D9488).toArgb(), Color(0xFF1A1C1F).toArgb(),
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
            surface = bg,
            onSurface = ink,
            surfaceVariant = surfaceRaised,
            onSurfaceVariant = inkSecondary,
            surfaceContainerLowest = bgUnder,
            surfaceContainerLow = surfaceWell,
            surfaceContainer = surface,
            surfaceContainerHigh = surfaceDock,
            surfaceContainerHighest = surfaceElevated,
            surfaceTint = Color.Transparent,
            outline = border,
            outlineVariant = borderLight,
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
            secondaryContainer = surfaceWell,
            onSecondaryContainer = ink,
            background = bg,
            onBackground = ink,
            surface = bg,
            onSurface = ink,
            surfaceVariant = surfaceWell,
            onSurfaceVariant = inkSecondary,
            surfaceContainerLowest = bg,
            surfaceContainerLow = bgUnder,
            surfaceContainer = surface,
            surfaceContainerHigh = surfaceDock,
            surfaceContainerHighest = surfaceElevated,
            surfaceTint = Color.Transparent,
            outline = border,
            outlineVariant = borderLight,
            error = danger,
            onError = Color.White,
            errorContainer = dangerSoft,
            onErrorContainer = danger,
        )
    }

    companion object {
        fun resolve(
            preset: CodexThemePreset,
            isDark: Boolean,
            amoledPureBlack: Boolean = false,
        ): CodexPalette = if (isDark) {
            val under = if (amoledPureBlack) Color(0xFF000000) else preset.darkUnder
            val canvas = if (amoledPureBlack) Color(0xFF000000) else preset.darkCanvas
            val accentSoftColor = if (preset == CodexThemePreset.Codex) {
                Color(0xFF0C253D)
            } else {
                preset.accentDark.copy(alpha = 0.16f)
            }
            CodexPalette(
                isDark = true,
                preset = preset,
                bgUnder = under,
                bg = canvas,
                surfaceWell = preset.darkWell,
                surface = preset.darkPanel,
                surfaceDock = preset.darkDock,
                surfaceRaised = preset.darkControl,
                surfaceElevated = preset.darkElevated,
                surfaceMuted = Color.White.copy(alpha = 0.05f),
                borderLight = Color.White.copy(alpha = 0.04f),
                border = Color.White.copy(alpha = 0.08f),
                borderStrong = Color.White.copy(alpha = 0.15f),
                ink = Color(0xFFFFFFFF),
                inkSecondary = Color.White.copy(alpha = 0.70f),
                inkMuted = Color(0xFF8A8A8E),
                ctaBg = Color(0xFFFFFFFF),
                ctaInk = Color(0xFF141414),
                accent = preset.accentDark,
                accentIcon = if (preset == CodexThemePreset.Codex) Color(0xFF7FC1FF) else preset.accentDark,
                accentSoft = accentSoftColor,
                onAccent = Color(0xFF0B1220),
                focusRing = Color(0xBF7FC1FF),
                success = Color(0xFF22C55E),
                successSoft = Color(0xFF22C55E).copy(alpha = 0.16f),
                warning = Color(0xFFF59E0B),
                warningSoft = Color(0xFFF59E0B).copy(alpha = 0.16f),
                danger = Color(0xFFEF4444),
                dangerSoft = Color(0xFFEF4444).copy(alpha = 0.16f),
                info = Color(0xFF6366F1),
                infoSoft = Color(0xFF6366F1).copy(alpha = 0.16f),
                diffAddedFg = Color(0xFF40C977),
                diffAddedBg = Color(0x3B40C977),
                diffRemovedFg = Color(0xFFFA423E),
                diffRemovedBg = Color(0x3BFA423E),
                reasoning = Color(0xFFA1A1AA),
                reasoningSoft = preset.darkWell,
                codeBg = Color(0xFF1F1F1F),
                scrim = Color.Black.copy(alpha = 0.44f),
            )
        } else {
            val inkBase = Color(0xFF1A1C1F)
            CodexPalette(
                isDark = false,
                preset = preset,
                bgUnder = preset.lightUnder,
                bg = preset.lightCanvas,
                surfaceWell = preset.lightWell,
                surface = preset.lightPanel,
                surfaceDock = preset.lightUnder,
                surfaceRaised = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFFFFFFF),
                surfaceMuted = inkBase.copy(alpha = 0.045f),
                borderLight = inkBase.copy(alpha = 0.05f),
                border = inkBase.copy(alpha = 0.08f),
                borderStrong = inkBase.copy(alpha = 0.12f),
                ink = inkBase,
                inkSecondary = inkBase.copy(alpha = 0.695f),
                inkMuted = inkBase.copy(alpha = 0.495f),
                ctaBg = inkBase,
                ctaInk = Color.White,
                accent = preset.accentLight,
                accentIcon = preset.accentLight,
                accentSoft = preset.accentLight.copy(alpha = 0.11f),
                onAccent = Color.White,
                focusRing = Color(0xFF3A83F7),
                success = Color(0xFF15803D),
                successSoft = Color(0xFF16A34A).copy(alpha = 0.12f),
                warning = Color(0xFFB45309),
                warningSoft = Color(0xFFD97706).copy(alpha = 0.12f),
                danger = Color(0xFFDC2626),
                dangerSoft = Color(0xFFDC2626).copy(alpha = 0.11f),
                info = Color(0xFF4F46E5),
                infoSoft = Color(0xFF4F46E5).copy(alpha = 0.11f),
                diffAddedFg = Color(0xFF00A240),
                diffAddedBg = Color(0x2600A240),
                diffRemovedFg = Color(0xFFBA2623),
                diffRemovedBg = Color(0x26BA2623),
                reasoning = Color(0xFF52525B),
                reasoningSoft = preset.lightUnder,
                codeBg = Color(0xFFF3F4F6),
                scrim = Color.Black.copy(alpha = 0.24f),
            )
        }
    }
}

/**
 * Zero-restart reactive theme & accessibility preference store.
 */
object CodexThemeStore {
    private const val PREFS_NAME = "codex_theme"
    private const val KEY_COLOR_MODE = "color_mode"
    private const val KEY_PRESET = "preset"
    private const val KEY_AMOLED_BLACK = "amoled_black"
    private const val KEY_REDUCE_BLUR = "reduce_blur"
    private const val KEY_REDUCE_MOTION = "reduce_motion"
    private const val KEY_SHIMMER_ENABLED = "shimmer_enabled"
    private const val KEY_TYPO_FONT_SCALE = "typo_font_scale"
    private const val KEY_TYPO_CODE_SCALE = "typo_code_scale"
    private const val KEY_TYPO_LINE_SPACING = "typo_line_spacing"
    private const val KEY_TYPO_PARA_SPACING = "typo_para_spacing"
    private const val KEY_TYPO_LINE_NUMBERS = "typo_line_numbers"
    private const val KEY_TYPO_WRAP_CODE = "typo_wrap_code"
    private const val KEY_TYPO_AUTO_COLLAPSE = "typo_auto_collapse"
    private const val KEY_TYPO_MATH = "typo_math"
    private const val KEY_TYPO_DIAGRAMS = "typo_diagrams"
    private const val KEY_TYPO_TREES = "typo_trees"
    private const val KEY_TYPO_ANSI = "typo_ansi"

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

    var amoledPureBlackState: Boolean by mutableStateOf(false)
        private set

    var reduceBlurState: Boolean by mutableStateOf(false)
        private set

    var reduceMotionState: Boolean by mutableStateOf(false)
        private set

    /** Independent shimmer toggle so users can disable shimmer while keeping progress indicators. */
    var shimmerEnabledState: Boolean by mutableStateOf(true)
        private set

    /** Reactive typography & rich-rendering preferences wired straight to [LocalRenderConfig]. */
    var renderConfigState: RenderConfig by mutableStateOf(RenderConfig())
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
        amoledPureBlackState = sp.getBoolean(KEY_AMOLED_BLACK, false)
        reduceBlurState = sp.getBoolean(KEY_REDUCE_BLUR, false)
        reduceMotionState = sp.getBoolean(KEY_REDUCE_MOTION, false)
        shimmerEnabledState = sp.getBoolean(KEY_SHIMMER_ENABLED, true)
        renderConfigState = RenderConfig(
            enableRichWebView = true,
            showLineNumbers = sp.getBoolean(KEY_TYPO_LINE_NUMBERS, false),
            wrapCodeLines = sp.getBoolean(KEY_TYPO_WRAP_CODE, false),
            autoCollapseLongCode = sp.getBoolean(KEY_TYPO_AUTO_COLLAPSE, true),
            enableMathRendering = sp.getBoolean(KEY_TYPO_MATH, true),
            enableDiagramRendering = sp.getBoolean(KEY_TYPO_DIAGRAMS, true),
            enableStructuredTrees = sp.getBoolean(KEY_TYPO_TREES, true),
            enableAnsiColors = sp.getBoolean(KEY_TYPO_ANSI, true),
            fontScale = sp.getFloat(KEY_TYPO_FONT_SCALE, 1.0f).coerceIn(0.85f, 1.30f),
            codeFontScale = sp.getFloat(KEY_TYPO_CODE_SCALE, 1.0f).coerceIn(0.85f, 1.25f),
            lineSpacingMultiplier = sp.getFloat(KEY_TYPO_LINE_SPACING, 1.0f).coerceIn(0.90f, 1.20f),
            paragraphSpacingDp = sp.getFloat(KEY_TYPO_PARA_SPACING, 8f).coerceIn(5f, 14f),
        )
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

    fun setAmoledPureBlack(enabled: Boolean) {
        amoledPureBlackState = enabled
        prefs?.edit()?.putBoolean(KEY_AMOLED_BLACK, enabled)?.apply()
    }

    fun setReduceBlur(enabled: Boolean) {
        reduceBlurState = enabled
        prefs?.edit()?.putBoolean(KEY_REDUCE_BLUR, enabled)?.apply()
    }

    fun setReduceMotion(enabled: Boolean) {
        reduceMotionState = enabled
        prefs?.edit()?.putBoolean(KEY_REDUCE_MOTION, enabled)?.apply()
    }

    fun setShimmerEnabled(enabled: Boolean) {
        shimmerEnabledState = enabled
        prefs?.edit()?.putBoolean(KEY_SHIMMER_ENABLED, enabled)?.apply()
    }

    fun updateRenderConfig(transform: (RenderConfig) -> RenderConfig) {
        val next = transform(renderConfigState)
        renderConfigState = next
        prefs?.edit()
            ?.putFloat(KEY_TYPO_FONT_SCALE, next.fontScale)
            ?.putFloat(KEY_TYPO_CODE_SCALE, next.codeFontScale)
            ?.putFloat(KEY_TYPO_LINE_SPACING, next.lineSpacingMultiplier)
            ?.putFloat(KEY_TYPO_PARA_SPACING, next.paragraphSpacingDp)
            ?.putBoolean(KEY_TYPO_LINE_NUMBERS, next.showLineNumbers)
            ?.putBoolean(KEY_TYPO_WRAP_CODE, next.wrapCodeLines)
            ?.putBoolean(KEY_TYPO_AUTO_COLLAPSE, next.autoCollapseLongCode)
            ?.putBoolean(KEY_TYPO_MATH, next.enableMathRendering)
            ?.putBoolean(KEY_TYPO_DIAGRAMS, next.enableDiagramRendering)
            ?.putBoolean(KEY_TYPO_TREES, next.enableStructuredTrees)
            ?.putBoolean(KEY_TYPO_ANSI, next.enableAnsiColors)
            ?.apply()
    }

    fun resetTypographyDefaults() {
        updateRenderConfig { RenderConfig() }
    }
}

val LocalCodexPalette = compositionLocalOf {
    CodexPalette.resolve(CodexThemePreset.Codex, isDark = true)
}

/** Bundled JetBrains Mono font family (regular, medium, bold) for code, diffs, timers & badges. */
val CodexMonoFontFamily: FontFamily = FontFamily(
    androidx.compose.ui.text.font.Font(app.codex.R.font.jetbrains_mono_regular, FontWeight.Normal),
    androidx.compose.ui.text.font.Font(app.codex.R.font.jetbrains_mono_medium, FontWeight.Medium),
    androidx.compose.ui.text.font.Font(app.codex.R.font.jetbrains_mono_bold, FontWeight.Bold),
)

/** Tabular monospace style for timers, line numbers, token counters, and +N -M diff counters. */
val CodexTabularMonoStyle = TextStyle(
    fontFamily = CodexMonoFontFamily,
    fontWeight = FontWeight.Medium,
    fontSize = 11.5.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

private val CodexTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.25).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 21.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
    ),
    labelSmall = CodexTabularMonoStyle,
)

private val CodexShapes = Shapes(
    extraSmall = RoundedCornerShape(CodexRadii.Button),
    small = RoundedCornerShape(CodexRadii.Code),
    medium = RoundedCornerShape(CodexRadii.Card),
    large = RoundedCornerShape(CodexRadii.DockInner),
    extraLarge = RoundedCornerShape(CodexRadii.Dock),
)

@Composable
fun CodexTheme(
    colorMode: CodexColorMode = CodexThemeStore.currentColorModeState,
    preset: CodexThemePreset = CodexThemeStore.currentPresetState,
    amoledPureBlack: Boolean = CodexThemeStore.amoledPureBlackState,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (colorMode) {
        CodexColorMode.System -> systemDark
        CodexColorMode.Light -> false
        CodexColorMode.Dark -> true
    }
    val palette = remember(preset, isDark, amoledPureBlack) {
        CodexPalette.resolve(preset, isDark, amoledPureBlack)
    }
    val renderConfig = CodexThemeStore.renderConfigState
    val renderStyle = remember(palette, renderConfig) { palette.toRenderStyle(renderConfig) }
    val terminalStyle = remember(palette) { palette.toTerminalStyle() }
    val materialScheme = remember(palette) { palette.toMaterialColorScheme() }

    ProvideCodexLocale {
        CompositionLocalProvider(
            LocalCodexPalette provides palette,
            LocalRenderStyle provides renderStyle,
            LocalRenderConfig provides renderConfig,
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
