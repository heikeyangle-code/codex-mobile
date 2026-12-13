package app.codex

import app.codex.ui.theme.CodexColorMode
import app.codex.ui.theme.CodexPalette
import app.codex.ui.theme.CodexThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexThemeTest {

    @Test
    fun upstreamTuiThemePresetNamesResolveAccurately() {
        assertEquals(CodexThemePreset.Codex, CodexThemePreset.fromConfigName("codex"))
        assertEquals(CodexThemePreset.Ada, CodexThemePreset.fromConfigName("ada"))
        assertEquals(CodexThemePreset.Davinci, CodexThemePreset.fromConfigName("davinci"))
        assertEquals(CodexThemePreset.CatppuccinMocha, CodexThemePreset.fromConfigName("catppuccin-mocha"))
        assertEquals(CodexThemePreset.Codex, CodexThemePreset.fromConfigName("unknown-theme"))
    }

    @Test
    fun allThemePresetsProduceValidRenderAndTerminalStyles() {
        for (preset in CodexThemePreset.entries) {
            val dark = CodexPalette.resolve(preset, isDark = true)
            assertTrue(dark.isDark)
            assertTrue(dark.toRenderStyle().isDark)
            assertEquals(16, dark.toTerminalStyle().ansiColors.size)

            val light = CodexPalette.resolve(preset, isDark = false)
            assertFalse(light.isDark)
            assertFalse(light.toRenderStyle().isDark)
            assertEquals(16, light.toTerminalStyle().ansiColors.size)
        }
    }

    @Test
    fun colorModeTagParsingFallsBackToSystem() {
        assertEquals(CodexColorMode.Dark, CodexColorMode.fromTag("dark"))
        assertEquals(CodexColorMode.Light, CodexColorMode.fromTag("light"))
        assertEquals(CodexColorMode.System, CodexColorMode.fromTag(null))
    }
}
