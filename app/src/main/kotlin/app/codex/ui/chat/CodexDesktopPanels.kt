package app.codex.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.X

/**
 * Custom-drawn Codex Desktop Sheet Frame — zero stock Material ModalBottomSheet chrome.
 *
 * Features:
 * - Floating dark/light obsidian-paper continuous squircle surface
 * - 0.5dp top specular highlight rim + subtle ambient depth border
 * - Bespoke 36x4dp tactile grab pill + standardized Desktop header bar
 * - Smooth IME & navigation bar padding
 */
@Composable
fun CodexDesktopSheet(
    title: String = "",
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    onDismiss: () -> Unit,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    maxHeightFraction: Float = 0.86f,
    showHeader: Boolean = true,
    contentPaddingHorizontal: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalCodexPalette.current
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    val topShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
    val rimColor = if (p.isDark) Color.White.copy(alpha = 0.13f) else Color.Black.copy(alpha = 0.08f)
    val topGlow = if (p.isDark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.55f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (p.isDark) 0.62f else 0.36f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(initialOffsetY = { it / 3 }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it / 3 }) + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .clip(topShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    p.surfaceElevated,
                                    p.bg,
                                ),
                            ),
                        )
                        .border(0.75.dp, rimColor, topShape)
                        .drawBehind {
                            // Subtle top specular highlight line matching Codex Desktop panels
                            drawLine(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, topGlow, Color.Transparent),
                                ),
                                start = Offset(size.width * 0.12f, 1.dp.toPx()),
                                end = Offset(size.width * 0.88f, 1.dp.toPx()),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .navigationBarsPadding()
                        .padding(top = 8.dp),
                ) {
                    // Custom tactile drag handle pill
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(p.inkMuted.copy(alpha = 0.32f)),
                    )
                    Spacer(Modifier.height(10.dp))

                    if (showHeader) {
                    // Standardized Codex Desktop Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (icon != null) {
                            val tint = iconTint ?: p.accent
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(codexSquircle(9.dp))
                                    .background(tint.copy(alpha = if (p.isDark) 0.16f else 0.12f))
                                    .border(0.5.dp, tint.copy(alpha = 0.28f), codexSquircle(9.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(icon, null, tint = tint, modifier = Modifier.size(15.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.5.sp,
                                ),
                                color = p.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                    color = p.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (headerActions != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                content = headerActions,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(codexSquircle(8.dp))
                                .background(p.surfaceWell)
                                .border(0.5.dp, p.borderLight, codexSquircle(8.dp))
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Lucide.X, null, tint = p.inkSecondary, modifier = Modifier.size(13.dp))
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(p.borderLight),
                    )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = (640 * maxHeightFraction).dp)
                            .padding(horizontal = contentPaddingHorizontal, vertical = if (showHeader) 12.dp else 4.dp),
                        content = content,
                    )
                }
            }
        }
    }
}

/**
 * Custom-drawn Codex Desktop Centered Dialog — replaces stock Material AlertDialog.
 */
@Composable
fun CodexDesktopDialog(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onDismiss: () -> Unit,
    confirmLabel: String,
    confirmEnabled: Boolean = true,
    confirmDestructive: Boolean = false,
    onConfirm: () -> Unit,
    cancelLabel: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(18.dp)
    val rimColor = if (p.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.09f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (p.isDark) 0.64f else 0.36f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(p.surfaceElevated)
                    .border(0.75.dp, rimColor, shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (icon != null) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(codexSquircle(8.dp))
                                .background(p.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(icon, null, tint = p.accent, modifier = Modifier.size(14.dp))
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.5.sp,
                            ),
                            color = p.ink,
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Button))
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Button))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = cancelLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = p.inkSecondary,
                        )
                    }
                    val ctaBg = when {
                        !confirmEnabled -> p.surfaceWell
                        confirmDestructive -> p.danger
                        else -> p.ctaBg
                    }
                    val ctaInk = when {
                        !confirmEnabled -> p.inkMuted
                        confirmDestructive -> Color.White
                        else -> p.ctaInk
                    }
                    Box(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Button))
                            .background(ctaBg)
                            .clickable(enabled = confirmEnabled, onClick = onConfirm)
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = confirmLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = ctaInk,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Bespoke Spotlight Search Input matching Codex Desktop Command Palette & Pickers.
 */
@Composable
fun CodexDesktopSearchInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    loading: Boolean = false,
    trailingHint: String? = null,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surfaceWell)
            .border(0.5.dp, p.border, shape)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 1.6.dp,
                color = p.accent,
            )
        } else {
            Icon(Lucide.Search, null, tint = p.inkMuted, modifier = Modifier.size(15.dp))
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.5.sp,
                    color = p.ink,
                ),
                cursorBrush = SolidColor(p.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(p.surfaceRaised)
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.X, null, tint = p.inkSecondary, modifier = Modifier.size(11.dp))
            }
        } else if (!trailingHint.isNullOrBlank()) {
            CodexDesktopKbdBadge(text = trailingHint)
        }
    }
}

/**
 * Crisp macOS / Codex Desktop keycap / command pill badge.
 */
@Composable
fun CodexDesktopKbdBadge(
    text: String,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (accent) p.accentSoft else p.surfaceWell)
            .border(
                width = 0.5.dp,
                color = if (accent) p.accent.copy(alpha = 0.35f) else p.border,
                shape = shape,
            )
            .padding(horizontal = 6.dp, vertical = 2.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = CodexTabularMonoStyle.copy(
                fontSize = 10.sp,
                fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (accent) p.accent else p.inkSecondary,
            maxLines = 1,
        )
    }
}

/**
 * Bespoke Codex Desktop section micro-header with optional count.
 */
@Composable
fun CodexDesktopSectionHeader(
    title: String,
    count: Int? = null,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
            ),
            color = p.inkMuted,
        )
        if (count != null) {
            Text(
                text = count.toString(),
                style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                color = p.inkMuted.copy(alpha = 0.72f),
            )
        }
    }
}

/**
 * Bespoke Codex Desktop Segmented Track for 2–4 tabs inside sheets.
 */
@Composable
fun CodexDesktopSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val trackShape = codexSquircle(11.dp)
    val thumbShape = codexSquircle(8.5.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(trackShape)
            .background(p.surfaceWell)
            .border(0.5.dp, p.borderLight, trackShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        labels.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(thumbShape)
                    .background(if (active) p.surfaceRaised else Color.Transparent)
                    .then(
                        if (active) Modifier.border(0.5.dp, p.border, thumbShape) else Modifier,
                    )
                    .clickable { onSelect(idx) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (active) p.ink else p.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}


/**
 * Action descriptor for [CodexDesktopActionSheet] — replaces ugly stock Material DropdownMenu.
 */
data class CodexDesktopActionItem(
    val icon: ImageVector,
    val label: String,
    val subtitle: String? = null,
    val accent: Boolean = false,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Bespoke custom-drawn Codex Desktop Action Sheet for context actions on threads, projects,
 * sections, and message bubbles (zero stock Material DropdownMenu chrome).
 */
@Composable
fun CodexDesktopActionSheet(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    actions: List<CodexDesktopActionItem>,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    CodexDesktopSheet(
        title = title,
        subtitle = subtitle,
        icon = icon,
        onDismiss = onDismiss,
        maxHeightFraction = 0.72f,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            actions.forEach { act ->
                val shape = codexSquircle(12.dp)
                val fg = when {
                    act.destructive -> p.danger
                    act.accent -> p.accent
                    else -> p.ink
                }
                val iconBg = when {
                    act.destructive -> p.dangerSoft
                    act.accent -> p.accentSoft
                    else -> p.surfaceWell
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (act.destructive) p.dangerSoft.copy(alpha = 0.45f) else p.surface)
                        .border(
                            width = 0.5.dp,
                            color = if (act.destructive) p.danger.copy(alpha = 0.28f) else p.borderLight,
                            shape = shape,
                        )
                        .clickable {
                            onDismiss()
                            act.onClick()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(codexSquircle(8.dp))
                            .background(iconBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = act.icon,
                            contentDescription = null,
                            tint = if (act.destructive) p.danger else if (act.accent) p.accent else p.inkSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = act.label,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!act.subtitle.isNullOrBlank()) {
                            Text(
                                text = act.subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = p.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
