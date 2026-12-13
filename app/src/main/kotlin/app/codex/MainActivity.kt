package app.codex

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import app.codex.ui.CodexAppRoot
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexColorMode
import app.codex.ui.theme.CodexTheme
import app.codex.ui.theme.CodexThemeStore

/**
 * Single-Activity entry point for Codex for Android.
 *
 * Cold-start invariant: triggers [CodexRuntimeController.boot] BEFORE `setContent {}`
 * so runtime verification/provisioning overlaps first Compose frame inflation.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Trigger idempotent runtime boot before Compose setContent {} (cold-start gate).
        CodexRuntimeController.shared.boot(applicationContext)

        setContent {
            val mode = CodexThemeStore.currentColorModeState
            val systemDark = isSystemInDarkTheme()
            val dark = when (mode) {
                CodexColorMode.System -> systemDark
                CodexColorMode.Light -> false
                CodexColorMode.Dark -> true
            }
            SideEffect {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            CodexTheme {
                CodexAppRoot()
            }
        }
    }
}
