package app.codex.ui

import androidx.compose.ui.graphics.Color
import app.codex.ui.cards.isDestructiveCommand
import app.codex.ui.theme.CodexPalette
import app.codex.ui.theme.CodexThemePreset
import app.codex.ui.workspace.CodexWorkspaceController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexFrontendContractTest {

    @Test
    fun `codex charcoal dark palette matches 7-tier surface tokens and AMOLED override`() {
        val dark = CodexPalette.resolve(CodexThemePreset.Codex, isDark = true, amoledPureBlack = false)
        assertEquals(Color(0xFF141414), dark.bgUnder)
        assertEquals(Color(0xFF181818), dark.bg)
        assertEquals(Color(0xFF1F1F1F), dark.surfaceWell)
        assertEquals(Color(0xFF222222), dark.surface)
        assertEquals(Color(0xFF272727), dark.surfaceDock)
        assertEquals(Color(0xFF2C2C2C), dark.surfaceRaised)
        assertEquals(Color(0xFF343434), dark.surfaceElevated)
        assertEquals(Color(0xFF339CFF), dark.accent)
        assertEquals(Color(0xFF40C977), dark.diffAddedFg)
        assertEquals(Color(0xFFFA423E), dark.diffRemovedFg)

        val amoled = CodexPalette.resolve(CodexThemePreset.Codex, isDark = true, amoledPureBlack = true)
        assertEquals(Color(0xFF000000), amoled.bgUnder)
        assertEquals(Color(0xFF000000), amoled.bg)
    }

    @Test
    fun `destructive command detector flags high-risk shell operations and ignores safe commands`() {
        assertTrue(isDestructiveCommand("rm -rf /tmp/build"))
        assertTrue(isDestructiveCommand("git reset --hard HEAD~3"))
        assertTrue(isDestructiveCommand("sudo apt-get purge python3"))
        assertFalse(isDestructiveCommand("git status --short"))
        assertFalse(isDestructiveCommand("./gradlew :app:testDebugUnitTest"))
    }

    @Test
    fun `workspace controller batches and consumes inline diff annotations cleanly`() {
        val ctrl = CodexWorkspaceController()
        assertNull(ctrl.consumeAnnotationsPrompt())
        ctrl.addInlineAnnotation("app/MainActivity.kt", 42, "enableEdgeToEdge()", "Ensure contrast on light theme")
        ctrl.addInlineAnnotation("app/CodexTheme.kt", 99, "val bg = Color(0xFF181818)", "Keep neutral charcoal")
        val prompt = ctrl.consumeAnnotationsPrompt()
        assertNotNull(prompt)
        assertTrue(prompt!!.contains("app/MainActivity.kt:42"))
        assertTrue(prompt.contains("app/CodexTheme.kt:99"))
        assertNull(ctrl.consumeAnnotationsPrompt())
    }
}
