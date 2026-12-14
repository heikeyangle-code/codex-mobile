package app.codex.ui.models

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexMonoFontFamily
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.X

/**
 * Flagship `CodexTheme` primitives for the Models & Providers screens and sheets.
 *
 * Designed with neutral charcoal / crisp light hierarchy, continuous squircles,
 * 0.5dp hairline borders, JetBrains Mono tabular micro-badges, and custom inset fields
 * (zero stock boxy `OutlinedTextField` chrome).
 */

internal val ModelsPageHorizontal: Dp = 16.dp
internal val ModelsCardPadding: Dp = 14.dp

@Composable
internal fun ModelsCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    accent: Boolean = false,
    horizontalPadding: Dp = ModelsPageHorizontal,
    content: @Composable () -> Unit,
) {
    val p = LocalCodexPalette.current
    val bg = if (accent) {
        lerp(p.surface, p.accent, if (p.isDark) 0.08f else 0.045f)
    } else {
        p.surface
    }
    val border = if (accent) p.accent.copy(alpha = if (p.isDark) 0.42f else 0.32f) else p.border
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding),
        shape = codexSquircle(CodexRadii.Card),
        color = bg,
        border = BorderStroke(0.5.dp, border),
    ) {
        Box(
            modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        ) {
            content()
        }
    }
}

@Composable
internal fun ModelsSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    horizontalPadding: Dp = ModelsPageHorizontal,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalCodexPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = horizontalPadding + 4.dp, end = horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = p.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            trailing?.invoke()
        }
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = p.inkSecondary,
            )
        }
    }
}

@Composable
internal fun ProviderAvatar(
    id: String,
    name: String,
    size: Dp = 38.dp,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(size * 0.28f)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (active) p.accentSoft else p.surfaceWell)
            .border(
                width = if (active) 1.dp else 0.5.dp,
                color = if (active) p.accent.copy(alpha = 0.7f) else p.border,
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = avatarInitial(name.ifBlank { id }),
            style = if (size >= 46.dp) {
                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
            } else {
                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
            },
            color = if (active) p.accent else p.ink,
        )
    }
}

@Composable
internal fun ConnectionPill(connection: ProviderConnection, modifier: Modifier = Modifier) {
    val p = LocalCodexPalette.current
    val color = when (connection) {
        ProviderConnection.Subscription, ProviderConnection.OAuth, ProviderConnection.Connected -> p.accent
        ProviderConnection.ApiKey, ProviderConnection.Saved, ProviderConnection.Custom -> p.success
        ProviderConnection.None -> p.inkMuted
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (connection.connected) color else color.copy(alpha = 0.45f)),
        )
        Text(
            text = connection.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                fontSize = 11.sp,
                fontWeight = if (connection.connected) FontWeight.Medium else FontWeight.Normal,
            ),
            color = if (connection.connected) color else p.inkMuted,
            maxLines = 1,
        )
    }
}

@Composable
internal fun TagPill(
    text: String,
    modifier: Modifier = Modifier,
    tone: Color? = null,
) {
    val p = LocalCodexPalette.current
    val isNeutral = tone == null
    val fg = tone ?: p.inkSecondary
    val bg = if (isNeutral) p.surfaceWell else fg.copy(alpha = if (p.isDark) 0.14f else 0.10f)
    val borderColor = if (isNeutral) p.border else fg.copy(alpha = 0.34f)
    val shape = RoundedCornerShape(6.dp)
    Text(
        text = text,
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(0.5.dp, borderColor, shape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagRow(
    tags: List<Pair<String, Boolean>>,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    if (tags.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        tags.forEach { (label, highlight) ->
            TagPill(label, tone = if (highlight) p.accent else null)
        }
    }
}

@Composable
internal fun ModelsDivider(startIndent: Dp = 0.dp) {
    val p = LocalCodexPalette.current
    Spacer(
        Modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .height(0.5.dp)
            .background(p.border),
    )
}

@Composable
internal fun ProviderRow(
    facts: ProviderFacts,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val hostHint = remember(facts.baseUrl) { shortEndpointHost(facts.baseUrl) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = ModelsCardPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProviderAvatar(facts.id, facts.title, active = facts.isActiveProvider)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = facts.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (facts.isActiveProvider || facts.configured) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                when {
                    facts.isActiveProvider -> TagPill(tr("当前", "Active"), tone = p.accent)
                    facts.usingSubscription -> TagPill(tr("订阅", "Sub"), tone = p.accent)
                    facts.usingOAuth -> TagPill("OAuth", tone = p.accent) // i18n-ok
                    facts.overridesBuiltin -> TagPill(tr("已覆盖", "Override"), tone = p.success)
                    facts.custom -> TagPill(tr("自定义", "Custom"))
                    facts.offersSubscription -> TagPill(tr("支持订阅", "Subscription"))
                    facts.offersWebLogin -> TagPill(tr("网页登录", "Web Login"))
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ConnectionPill(facts.connection)
                val extra = listOfNotNull(
                    if (facts.modelCount > 0) tr("${facts.modelCount} 模型", "${facts.modelCount} models") else null,
                    hostHint,
                ).joinToString(" · ")
                if (extra.isNotEmpty()) {
                    Text(
                        text = extra,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Icon(
            imageVector = Lucide.ChevronRight,
            contentDescription = null,
            tint = p.inkMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModelRow(
    model: ModelFacts,
    current: Boolean,
    selected: Boolean = current,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    showProvider: String? = null,
) {
    val p = LocalCodexPalette.current
    val bg = if (selected) p.accent.copy(alpha = if (p.isDark) 0.11f else 0.07f) else Color.Transparent
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bg)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = model.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (current || selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (onClick == null) p.inkSecondary else p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (current) TagPill(tr("当前", "Active"), tone = p.accent)
            }
            if (model.name.isNotBlank() && model.name != model.id) {
                Text(
                    text = model.id,
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val tags = capabilityTags(model)
            if (tags.isNotEmpty() || showProvider != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (showProvider != null) {
                        Text(
                            text = showProvider,
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                            maxLines = 1,
                        )
                    }
                    tags.forEach { (label, highlight) ->
                        TagPill(label, tone = if (highlight) p.accent else null)
                    }
                }
            }
        }
        if (selected || current) {
            Icon(
                imageVector = Lucide.Check,
                contentDescription = null,
                tint = p.accent,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
internal fun CodexSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(p.surfaceWell)
            .border(if (focused) 1.dp else 0.5.dp, if (focused) p.focusRing else p.border, shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Lucide.Search, null, tint = p.inkMuted, modifier = Modifier.size(15.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = p.ink),
                cursorBrush = SolidColor(p.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(p.surfaceMuted)
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.X, tr("清空", "Clear"), tint = p.inkMuted, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@Composable
internal fun CodexInsetField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minHeight: Dp = 42.dp,
    monospace: Boolean = true,
    secret: Boolean = false,
    clearable: Boolean = false,
    hasError: Boolean = false,
    keyboardType: KeyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalCodexPalette.current
    var focused by remember { mutableStateOf(false) }
    var revealed by remember(secret) { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val borderColor = when {
        hasError -> p.danger.copy(alpha = 0.8f)
        focused -> p.focusRing
        else -> p.border
    }
    val style = if (monospace) {
        MaterialTheme.typography.bodyMedium.copy(fontFamily = CodexMonoFontFamily, fontSize = 12.5.sp, color = p.ink)
    } else {
        MaterialTheme.typography.bodyMedium.copy(color = p.ink)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .background(p.surfaceWell)
            .border(if (focused || hasError) 1.dp else 0.5.dp, borderColor, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.weight(1f), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = style.copy(color = p.inkMuted),
                    maxLines = if (singleLine) 1 else 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = style,
                cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(
                    keyboardType = keyboardType,
                    autoCorrectEnabled = !monospace && !secret && keyboardType == KeyboardType.Text,
                ),
                visualTransformation = if (secret && !revealed) {
                    VisualTransformation { txt ->
                        TransformedText(AnnotatedString("\u2022".repeat(txt.length)), OffsetMapping.Identity)
                    }
                } else VisualTransformation.None,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
        if (clearable && singleLine && !secret && value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.X, tr("清空", "Clear"), tint = p.inkMuted, modifier = Modifier.size(13.dp))
            }
        }
        if (secret) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { revealed = !revealed },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (revealed) Lucide.EyeOff else Lucide.Eye,
                    contentDescription = if (revealed) tr("隐藏", "Hide") else tr("显示", "Show"),
                    tint = p.inkSecondary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
internal fun LabeledField(
    label: String,
    value: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    secret: Boolean = false,
    monospace: Boolean = true,
    keyboardType: KeyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
    clearable: Boolean = false,
    supporting: String? = null,
    error: String? = null,
    labelTrailing: (@Composable () -> Unit)? = null,
    onChange: (String) -> Unit,
) {
    val p = LocalCodexPalette.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = p.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            labelTrailing?.invoke()
        }
        CodexInsetField(
            value = value,
            onValueChange = onChange,
            placeholder = placeholder,
            singleLine = singleLine,
            minHeight = if (singleLine) 42.dp else 78.dp,
            monospace = monospace,
            secret = secret,
            clearable = clearable,
            hasError = !error.isNullOrBlank(),
            keyboardType = keyboardType,
        )
        if (!error.isNullOrBlank()) {
            Text(error, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp), color = p.danger)
        } else if (!supporting.isNullOrBlank()) {
            Text(supporting, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp), color = p.inkMuted)
        }
    }
}

@Composable
internal fun CodexChip(
    text: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(9.dp)
    val bg = when {
        selected -> p.accentSoft
        else -> p.surfaceWell
    }
    val border = if (selected) p.accent.copy(alpha = 0.6f) else p.border
    val fg = when {
        !enabled -> p.inkMuted.copy(alpha = 0.5f)
        selected -> p.accent
        else -> p.inkSecondary
    }
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(0.5.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
internal fun CodexSegmentedTrack(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val outer = RoundedCornerShape(11.dp)
    val inner = RoundedCornerShape(8.5.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(outer)
            .background(p.surfaceWell)
            .border(0.5.dp, p.border, outer)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(inner)
                    .background(if (selected) p.surfaceRaised else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(0.5.dp, p.borderStrong, inner) else Modifier,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelect(idx) },
                    )
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (selected) p.ink else p.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun FormActionChip(
    label: String,
    icon: ImageVector? = null,
    accent: Boolean = false,
    loading: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(8.dp)
    val bg = if (accent) p.accentSoft else p.surfaceWell
    val border = if (accent) p.accent.copy(alpha = 0.55f) else p.border
    val fg = when {
        !enabled -> p.inkMuted.copy(alpha = 0.5f)
        accent -> p.accent
        else -> p.ink
    }
    Row(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(0.5.dp, border, shape)
            .clickable(enabled = enabled && !loading, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(12.dp),
                strokeWidth = 1.6.dp,
                color = fg,
            )
        } else if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(13.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
internal fun FormBanner(
    text: String,
    tone: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    title: String? = null,
    monoDetail: String? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = tone.copy(alpha = if (p.isDark) 0.12f else 0.08f),
        border = BorderStroke(0.5.dp, tone.copy(alpha = 0.38f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onDismiss != null) Modifier.clickable(onClick = onDismiss) else Modifier)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(icon, null, tint = tone, modifier = Modifier.padding(top = 1.dp).size(15.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = tone,
                    )
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (title.isNullOrBlank()) tone else p.inkSecondary,
                )
                if (!monoDetail.isNullOrBlank()) {
                    Text(
                        text = monoDetail,
                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                        color = p.inkMuted,
                    )
                }
            }
            if (onDismiss != null) {
                Icon(Lucide.X, tr("关闭", "Dismiss"), tint = p.inkMuted, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
internal fun ModelsToggleRow(
    title: String,
    supporting: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = p.ink,
            )
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = p.inkMuted,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onAccent,
                checkedTrackColor = p.accent,
                uncheckedThumbColor = p.inkSecondary,
                uncheckedTrackColor = p.surfaceWell,
                uncheckedBorderColor = p.borderStrong,
            ),
        )
    }
}

@Composable
internal fun PrimaryAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fullWidth: Boolean = false,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .then(if (fullWidth) Modifier.fillMaxWidth().heightIn(min = 42.dp) else Modifier.heightIn(min = 38.dp))
            .clip(shape)
            .background(if (enabled) p.ctaBg else p.surfaceWell)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
            color = if (enabled) p.ctaInk else p.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SecondaryAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fullWidth: Boolean = false,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .then(if (fullWidth) Modifier.fillMaxWidth().heightIn(min = 42.dp) else Modifier.heightIn(min = 38.dp))
            .clip(shape)
            .background(p.surfaceWell)
            .border(0.5.dp, p.borderStrong, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp),
            color = if (enabled) p.ink else p.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DestructiveAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fullWidth: Boolean = false,
) {
    val p = LocalCodexPalette.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .then(if (fullWidth) Modifier.fillMaxWidth().heightIn(min = 42.dp) else Modifier.heightIn(min = 38.dp))
            .clip(shape)
            .background(if (enabled) p.dangerSoft else p.surfaceWell)
            .border(0.5.dp, if (enabled) p.danger.copy(alpha = 0.45f) else p.border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp),
            color = if (enabled) p.danger else p.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ActionRow(
    title: String,
    detail: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = ModelsCardPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(p.surfaceWell)
                .border(0.5.dp, p.border, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = p.ink, modifier = Modifier.size(17.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = p.ink,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = p.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
    }
}
