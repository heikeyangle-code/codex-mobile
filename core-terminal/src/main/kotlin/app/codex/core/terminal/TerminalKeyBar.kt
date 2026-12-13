package app.codex.core.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Compact extra-keys strip for mobile terminal ergonomics (ESC, TAB, CTRL, ALT, arrows, symbols).
 * Styled purely via [LocalTerminalStyle].
 */
@Composable
fun TerminalKeyBar(
    ctrlActive: Boolean,
    altActive: Boolean,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onSendSequence: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: TerminalStyle = LocalTerminalStyle.current,
) {
    val haptic = LocalHapticFeedback.current
    val keys = listOf(
        "ESC" to "\u001B",
        "TAB" to "\t",
        "CTRL" to null,
        "ALT" to null,
        "←" to "\u001B[D",
        "↓" to "\u001B[B",
        "↑" to "\u001B[A",
        "→" to "\u001B[C",
        "/" to "/",
        "-" to "-",
        "|" to "|",
        "~" to "~",
        "Ctrl+C" to "\u0003",
        "Ctrl+D" to "\u0004",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(style.keyBarBackground)
            .border(0.5.dp, style.border)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((label, seq) in keys) {
            val active = (label == "CTRL" && ctrlActive) || (label == "ALT" && altActive)
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (active) style.keyActiveBackground else style.keyBackground)
                    .border(0.5.dp, style.border, RoundedCornerShape(8.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        when (label) {
                            "CTRL" -> onToggleCtrl()
                            "ALT" -> onToggleAlt()
                            else -> if (seq != null) onSendSequence(seq)
                        }
                    }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = style.keyForeground,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}
