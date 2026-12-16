package app.codex

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.lifecycleScope
import app.codex.core.terminal.CodexEngineController
import app.codex.protocol.CommandExecutionApprovalDecision
import app.codex.protocol.FileChangeApprovalDecision
import app.codex.protocol.ServerRequestKind
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.CodexAppRoot
import app.codex.ui.chat.CodexChatController
import app.codex.ui.chat.respondCommandApproval
import app.codex.ui.chat.respondFileChangeApproval
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexColorMode
import app.codex.ui.theme.CodexTheme
import app.codex.ui.theme.CodexThemeStore
import kotlinx.coroutines.launch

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

        // Wire lockscreen/notification quick Approve / Decline actions to the head pending approval.
        CodexEngineController.onQuickApprovalAction = { approved ->
            val pending = CodexAppServerHost.shared.session.value.pendingRequests.firstOrNull()
            if (pending != null) {
                when (pending.kind) {
                    ServerRequestKind.CommandExecutionApproval,
                    ServerRequestKind.LegacyExecCommandApproval -> {
                        CodexChatController.shared.respondCommandApproval(
                            pending.id,
                            if (approved) CommandExecutionApprovalDecision.Accept else CommandExecutionApprovalDecision.Decline,
                        )
                    }
                    ServerRequestKind.FileChangeApproval,
                    ServerRequestKind.LegacyApplyPatchApproval -> {
                        CodexChatController.shared.respondFileChangeApproval(
                            pending.id,
                            if (approved) FileChangeApprovalDecision.Accept else FileChangeApprovalDecision.Decline,
                        )
                    }
                    else -> Unit
                }
            }
        }

        handleInboundIntent(intent)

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

    override fun onResume() {
        super.onResume()
        // Automatically reconnect or respawn the local app-server & reconcile active thread
        // after backgrounding, Doze, or LMK kill — unless the user explicitly stopped it.
        lifecycleScope.launch {
            val bootPhase = CodexRuntimeController.shared.state.value.phase
            if (bootPhase == CodexRuntimeController.BootPhase.Ready && !CodexAppServerHost.shared.isStoppedByUser) {
                CodexAppServerHost.shared.ensureConnected(context = applicationContext)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInboundIntent(intent)
    }

    private fun handleInboundIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                if (!sharedText.isNullOrBlank()) {
                    CodexChatController.shared.injectIntoDraft(sharedText)
                }
            }
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                if (uri.scheme == "codex") {
                    val segs = uri.pathSegments.orEmpty()
                    if (uri.host == "thread" && segs.isNotEmpty()) {
                        CodexChatController.shared.openThread(segs.first())
                    } else {
                        uri.getQueryParameter("prompt")?.takeIf { it.isNotBlank() }?.let {
                            CodexChatController.shared.injectIntoDraft(it)
                        }
                    }
                }
            }
        }
    }
}
