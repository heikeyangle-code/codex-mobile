package app.codex.core.render

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Pure-data visual style injected into `:core-render` by the upper UI theme (`CodexTheme`).
 * Keeps `:core-render` 100% theme-agnostic with zero coupling to application themes.
 */
@Immutable
data class RenderSyntaxPalette(
    val plain: Color,
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val type: Color,
    val function: Color,
    val operator: Color,
    val punctuation: Color,
    val property: Color,
    val constant: Color,
    val diffAdded: Color = Color(0xFF6FDD8B),
    val diffRemoved: Color = Color(0xFFFF8E88),
)

@Immutable
data class RenderStyle(
    val isDark: Boolean,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val link: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceCode: Color,
    val border: Color,
    val blockquoteBar: Color,
    val diffAddedBg: Color,
    val diffAddedFg: Color,
    val diffRemovedBg: Color,
    val diffRemovedFg: Color,
    val diffHunkBg: Color,
    val diffHunkFg: Color,
    val syntax: RenderSyntaxPalette,
    val infoColor: Color = accent,
    val successColor: Color = diffAddedFg,
    val warningColor: Color = if (isDark) Color(0xFFF0B429) else Color(0xFFB45309),
    val dangerColor: Color = diffRemovedFg,
    val notePurple: Color = if (isDark) Color(0xFFC084FC) else Color(0xFF7C3AED),
    val bodyFontFamily: FontFamily = FontFamily.SansSerif,
    val monoFontFamily: FontFamily = FontFamily.Monospace,
    val bodyFontSize: TextUnit = 15.sp,
    val bodyLineHeight: TextUnit = 24.sp,
    val codeFontSize: TextUnit = 12.8.sp,
    val codeLineHeight: TextUnit = 19.5.sp,
    val cardRadius: Dp = 12.dp,
    val codeRadius: Dp = 10.dp,
) {
    /** Applies user typography scale preferences cleanly while preserving proportions. */
    fun withTypography(config: RenderConfig): RenderStyle {
        val bodyScale = config.fontScale.coerceIn(0.85f, 1.35f)
        val codeScale = config.codeFontScale.coerceIn(0.80f, 1.30f)
        val lineMult = config.lineSpacingMultiplier.coerceIn(0.88f, 1.25f)
        return copy(
            bodyFontSize = (bodyFontSize.value * bodyScale).sp,
            bodyLineHeight = (bodyLineHeight.value * bodyScale * lineMult).sp,
            codeFontSize = (codeFontSize.value * codeScale).sp,
            codeLineHeight = (codeLineHeight.value * codeScale * lineMult).sp,
        )
    }

    companion object {
        val DefaultDark = RenderStyle(
            isDark = true,
            textPrimary = Color(0xFFECEEF2),
            textSecondary = Color(0xFFA7B0BE),
            textMuted = Color(0xFF727C8C),
            accent = Color(0xFF58A6FF),
            link = Color(0xFF6CB6FF),
            surface = Color(0xFF111317),
            surfaceElevated = Color(0xFF171A20),
            surfaceCode = Color(0xFF0D0F13),
            border = Color(0xFF272C36),
            blockquoteBar = Color(0xFF3E4656),
            diffAddedBg = Color(0x262EA043),
            diffAddedFg = Color(0xFF6FDD8B),
            diffRemovedBg = Color(0x26F85149),
            diffRemovedFg = Color(0xFFFF8E88),
            diffHunkBg = Color(0x1F58A6FF),
            diffHunkFg = Color(0xFF79C0FF),
            syntax = RenderSyntaxPalette(
                plain = Color(0xFFE6EDF3),
                keyword = Color(0xFFFF7B72),
                string = Color(0xFFA5D6FF),
                comment = Color(0xFF8B949E),
                number = Color(0xFF79C0FF),
                type = Color(0xFFFFA657),
                function = Color(0xFFD2A8FF),
                operator = Color(0xFFFF7B72),
                punctuation = Color(0xFFB1BAC4),
                property = Color(0xFF79C0FF),
                constant = Color(0xFF79C0FF),
                diffAdded = Color(0xFF6FDD8B),
                diffRemoved = Color(0xFFFF8E88),
            ),
        )

        val DefaultLight = RenderStyle(
            isDark = false,
            textPrimary = Color(0xFF14171D),
            textSecondary = Color(0xFF4B5563),
            textMuted = Color(0xFF7A8596),
            accent = Color(0xFF0969DA),
            link = Color(0xFF0969DA),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFF6F8FA),
            surfaceCode = Color(0xFFF3F5F8),
            border = Color(0xFFD8DEE6),
            blockquoteBar = Color(0xFFC2CBD6),
            diffAddedBg = Color(0x241A7F37),
            diffAddedFg = Color(0xFF116329),
            diffRemovedBg = Color(0x24CF222E),
            diffRemovedFg = Color(0xFFA40E26),
            diffHunkBg = Color(0x1A0969DA),
            diffHunkFg = Color(0xFF0550AE),
            syntax = RenderSyntaxPalette(
                plain = Color(0xFF24292F),
                keyword = Color(0xFFCF222E),
                string = Color(0xFF0A3069),
                comment = Color(0xFF6E7781),
                number = Color(0xFF0550AE),
                type = Color(0xFF953800),
                function = Color(0xFF8250DF),
                operator = Color(0xFFCF222E),
                punctuation = Color(0xFF57606A),
                property = Color(0xFF0550AE),
                constant = Color(0xFF0550AE),
                diffAdded = Color(0xFF116329),
                diffRemoved = Color(0xFFA40E26),
            ),
        )
    }
}

@Immutable
data class RenderConfig(
    val enableRichWebView: Boolean = true,
    val showLineNumbers: Boolean = false,
    val wrapCodeLines: Boolean = false,
    val autoCollapseLongCode: Boolean = true,
    val enableMathRendering: Boolean = true,
    val enableDiagramRendering: Boolean = true,
    val enableStructuredTrees: Boolean = true,
    val enableAnsiColors: Boolean = true,
    val fontScale: Float = 1.0f,
    val codeFontScale: Float = 1.0f,
    val lineSpacingMultiplier: Float = 1.0f,
    val paragraphSpacingDp: Float = 8f,
)

val LocalRenderStyle = compositionLocalOf { RenderStyle.DefaultDark }
val LocalRenderConfig = compositionLocalOf { RenderConfig() }
val LocalRowToggleAnchor = compositionLocalOf<(() -> Unit)?> { null }
val LocalCodexLinkHandler = compositionLocalOf<((String) -> Unit)?> { null }
