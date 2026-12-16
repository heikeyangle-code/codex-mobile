package app.codex.core.render

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import kotlinx.coroutines.delay

/**
 * 96-entry LRU cache converting ANSI SGR + OSC 8 terminal output into themed [AnnotatedString].
 * Supports 16-color theme-adaptive ANSI palettes, 256-color xterm cube, 24-bit TrueColor,
 * bold/dim/italic/underline/strikethrough/inverse, and clickable OSC 8 hyperlinks.
 */
object AnsiAnnotatedCache {
    private const val MAX_ENTRIES = 96

    private val lock = Any()
    private val cache = object : LinkedHashMap<String, AnnotatedString>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?): Boolean =
            size > MAX_ENTRIES
    }

    fun render(
        raw: String,
        style: RenderStyle,
        onOpenLink: ((String) -> Unit)? = null,
    ): AnnotatedString {
        if (raw.isEmpty()) return AnnotatedString("")
        // Fast path: plain ASCII/UTF-8 with zero ESC bytes.
        if (raw.indexOf('\u001B') < 0) return AnnotatedString(raw)

        val key = "${style.isDark}|${style.textPrimary.value}|${raw.hashCode()}|${raw.length}"
        if (onOpenLink == null) {
            synchronized(lock) { cache[key]?.let { return it } }
        }

        val rendered = buildAnsiAnnotated(raw, style, onOpenLink)
        if (onOpenLink == null) {
            synchronized(lock) { cache[key] = rendered }
        }
        return rendered
    }

    fun clear() {
        synchronized(lock) { cache.clear() }
    }

    private fun buildAnsiAnnotated(
        raw: String,
        style: RenderStyle,
        onOpenLink: ((String) -> Unit)?,
    ): AnnotatedString {
        val segments = Ansi.parse(raw)
        if (segments.isEmpty()) return AnnotatedString("")
        return buildAnnotatedString {
            for (seg in segments) {
                if (seg.text.isEmpty()) continue
                val start = length
                append(seg.text)
                val end = length
                val span = toSpanStyle(seg, style)
                if (span != null) {
                    addStyle(span, start, end)
                }
                val linkUrl = seg.link
                if (!linkUrl.isNullOrBlank()) {
                    val linkColor = style.link
                    val linkStyle = TextLinkStyles(
                        style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                    )
                    if (onOpenLink != null) {
                        addLink(
                            LinkAnnotation.Clickable(
                                tag = "osc8",
                                styles = linkStyle,
                                linkInteractionListener = { onOpenLink(linkUrl) },
                            ),
                            start = start,
                            end = end,
                        )
                    } else {
                        addLink(
                            LinkAnnotation.Url(url = linkUrl, styles = linkStyle),
                            start = start,
                            end = end,
                        )
                    }
                }
            }
        }
    }

    private fun toSpanStyle(s: Ansi.Span, render: RenderStyle): SpanStyle? {
        if (s.foreground == null &&
            s.background == null &&
            !s.bold &&
            !s.dim &&
            !s.italic &&
            !s.underline &&
            !s.inverse &&
            !s.strikethrough
        ) {
            return null
        }
        val rawFg = s.foreground?.let { resolveRgb(it, render.isDark) }
        val rawBg = s.background?.let { resolveRgb(it, render.isDark) }
        val effectiveFg: Color
        val effectiveBg: Color
        if (s.inverse) {
            effectiveFg = rawBg ?: render.surfaceCode
            effectiveBg = rawFg ?: render.textPrimary
        } else {
            effectiveFg = rawFg ?: Color.Unspecified
            effectiveBg = rawBg ?: Color.Unspecified
        }
        val finalFg = if (s.dim) {
            val base = if (effectiveFg != Color.Unspecified) effectiveFg else render.textPrimary
            base.copy(alpha = (base.alpha * 0.56f).coerceIn(0.25f, 1f))
        } else {
            effectiveFg
        }
        val deco = when {
            s.underline && s.strikethrough -> TextDecoration.combine(
                listOf(TextDecoration.Underline, TextDecoration.LineThrough),
            )
            s.underline -> TextDecoration.Underline
            s.strikethrough -> TextDecoration.LineThrough
            else -> null
        }
        return SpanStyle(
            color = finalFg,
            background = effectiveBg,
            fontWeight = if (s.bold) FontWeight.SemiBold else null,
            fontStyle = if (s.italic) FontStyle.Italic else null,
            textDecoration = deco,
        )
    }

    /**
     * Converts a 24-bit `0xRRGGBB` ANSI color into a theme-calibrated Compose [Color],
     * gently lifting overly dark foregrounds on dark surfaces and darkening overly bright
     * foregrounds on light surfaces so terminal output stays legible across all 15 presets.
     */
    internal fun resolveRgb(rgb24: Int, isDark: Boolean): Color {
        val r = (rgb24 ushr 16) and 0xFF
        val g = (rgb24 ushr 8) and 0xFF
        val b = rgb24 and 0xFF
        val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        return when {
            isDark && lum < 0.28f -> Color(
                red = (r + 72).coerceAtMost(255),
                green = (g + 72).coerceAtMost(255),
                blue = (b + 72).coerceAtMost(255),
            )
            !isDark && lum > 0.72f -> Color(
                red = (r * 0.62f).toInt().coerceIn(0, 255),
                green = (g * 0.62f).toInt().coerceIn(0, 255),
                blue = (b * 0.62f).toInt().coerceIn(0, 255),
            )
            else -> Color(r, g, b)
        }
    }
}

/**
 * Publication-grade ANSI terminal output renderer used by both `CommandExecutionRow`
 * and fenced `ansi`/`terminal`/`console` Markdown blocks.
 */
@Composable
fun CodexAnsiBlock(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    showChrome: Boolean = true,
    maxPreviewLines: Int = 24,
) {
    val style = LocalRenderStyle.current
    val config = LocalRenderConfig.current
    val ctx = LocalContext.current
    val linkHandler = LocalCodexLinkHandler.current
    val toggleAnchor = LocalRowToggleAnchor.current

    val cleanLines = remember(text) { text.trimEnd('\n').lines() }
    val tooLong = cleanLines.size > maxPreviewLines
    var expanded by remember(text.length > 0) { mutableStateOf(!tooLong) }
    var wrapLines by remember(config.wrapCodeLines) { mutableStateOf(config.wrapCodeLines) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }

    val displayedRaw = remember(text, expanded, maxPreviewLines) {
        if (expanded || !tooLong) {
            text.trimEnd('\n')
        } else {
            cleanLines.take(maxPreviewLines).joinToString("\n")
        }
    }

    val rendered = remember(displayedRaw, style, config.enableAnsiColors, linkHandler) {
        if (config.enableAnsiColors) {
            AnsiAnnotatedCache.render(displayedRaw, style, onOpenLink = linkHandler)
        } else {
            AnnotatedString(Ansi.strip(displayedRaw))
        }
    }

    val shape = RoundedCornerShape(style.codeRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(style.surfaceCode)
            .border(0.75.dp, style.border, shape),
    ) {
        if (showChrome) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(style.surfaceElevated.copy(alpha = 0.72f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title?.takeIf { it.isNotBlank() } ?: "ANSI",
                    color = style.textSecondary,
                    fontFamily = style.monoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (wrapLines) tr("横向滚动", "Scroll") else tr("换行", "Wrap"),
                    color = style.textMuted,
                    fontSize = 10.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .clickable {
                            toggleAnchor?.invoke()
                            wrapLines = !wrapLines
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Text(
                    text = if (copied) tr("已复制", "Copied") else tr("复制", "Copy"),
                    color = if (copied) style.successColor else style.accent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("codex-ansi", Ansi.strip(text)))
                            copied = true
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            HorizontalDivider(color = style.border.copy(alpha = 0.75f), thickness = 0.5.dp)
        }

        val bodyModifier = if (wrapLines) {
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .horizontalScrollAxisLock()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp)
        }

        Box(modifier = bodyModifier) {
            Text(
                text = rendered,
                style = TextStyle(
                    color = style.textPrimary,
                    fontFamily = style.monoFontFamily,
                    fontSize = (style.codeFontSize.value * 0.94f).sp,
                    lineHeight = (style.codeLineHeight.value * 0.94f).sp,
                    fontFeatureSettings = "tnum",
                ),
                softWrap = wrapLines,
            )
        }

        if (tooLong) {
            HorizontalDivider(color = style.border.copy(alpha = 0.6f), thickness = 0.5.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        toggleAnchor?.invoke()
                        expanded = !expanded
                    }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (expanded) {
                        tr("收起终端输出", "Collapse output")
                    } else {
                        tr(
                            "展开全部 ${cleanLines.size} 行输出",
                            "Show all ${cleanLines.size} lines",
                        )
                    },
                    color = style.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * Publication-grade unified Diff viewer with:
 * - Dual old/new tabular line-number gutters
 * - Word-level inline highlights ([WordDiff.computeInlineHighlights]) across paired `-`/`+` blocks
 * - Soft-tinted row backgrounds & crisp accent gutters
 * - 2D horizontal axis lock so wide diffs scroll effortlessly inside `LazyColumn`
 * - Zero `BoxWithConstraints` or `SubcomposeLayout` (100% LazyColumn-safe!)
 */
@Composable
fun CodexDiffBlock(
    diffText: String,
    modifier: Modifier = Modifier,
    filePath: String? = null,
    maxPreviewLines: Int = 40,
) {
    val style = LocalRenderStyle.current
    val ctx = LocalContext.current
    val toggleAnchor = LocalRowToggleAnchor.current

    val hunks = remember(diffText) { DiffParser.parse(diffText) }
    val stats = remember(hunks) { DiffParser.stats(hunks) }
    val flatRows = remember(hunks) { buildInlineDiffRows(hunks) }
    val tooLong = flatRows.size > maxPreviewLines
    var expanded by remember(diffText.hashCode()) { mutableStateOf(!tooLong) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }

    val visibleRows = remember(flatRows, expanded, maxPreviewLines) {
        if (expanded || !tooLong) flatRows else flatRows.take(maxPreviewLines)
    }

    val shape = RoundedCornerShape(style.codeRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(style.surfaceCode)
            .border(0.75.dp, style.border, shape),
    ) {
        // Header strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(style.surfaceElevated.copy(alpha = 0.78f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = filePath?.takeIf { it.isNotBlank() } ?: "DIFF",
                color = style.textSecondary,
                fontFamily = style.monoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (stats.added > 0) {
                Text(
                    text = "+${stats.added}",
                    color = style.diffAddedFg,
                    fontFamily = style.monoFontFamily,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (stats.removed > 0) {
                Text(
                    text = "-${stats.removed}",
                    color = style.diffRemovedFg,
                    fontFamily = style.monoFontFamily,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = if (copied) tr("已复制", "Copied") else tr("复制补丁", "Copy patch"),
                color = if (copied) style.successColor else style.accent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .clickable {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("codex-diff", diffText))
                        copied = true
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        HorizontalDivider(color = style.border.copy(alpha = 0.75f), thickness = 0.5.dp)

        if (visibleRows.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScrollAxisLock()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = diffText.trimEnd(),
                    style = TextStyle(
                        color = style.textPrimary,
                        fontFamily = style.monoFontFamily,
                        fontSize = style.codeFontSize,
                        lineHeight = style.codeLineHeight,
                    ),
                )
            }
        } else {
            val hScroll = rememberScrollState()
            val gutterColor = style.textMuted.copy(alpha = 0.75f)
            val codeSize = (style.codeFontSize.value * 0.93f).sp
            val lineHeight = (style.codeLineHeight.value * 0.94f).sp
            val monoStyle = TextStyle(
                fontFamily = style.monoFontFamily,
                fontSize = codeSize,
                lineHeight = lineHeight,
                fontFeatureSettings = "tnum",
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScrollAxisLock()
                    .horizontalScroll(hScroll)
                    .padding(vertical = 4.dp),
            ) {
                Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                    for (row in visibleRows) {
                        when (row) {
                            is DiffRenderRow.HunkHeader -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(style.diffHunkBg)
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = row.header,
                                        style = monoStyle.copy(
                                            color = style.diffHunkFg,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        maxLines = 1,
                                    )
                                }
                            }
                            is DiffRenderRow.CodeLine -> {
                                val bg = when (row.kind) {
                                    DiffLineKind.Added -> style.diffAddedBg
                                    DiffLineKind.Removed -> style.diffRemovedBg
                                    DiffLineKind.HunkHeader -> style.diffHunkBg
                                    DiffLineKind.Context, DiffLineKind.Meta -> Color.Transparent
                                }
                                val fg = when (row.kind) {
                                    DiffLineKind.Added -> style.diffAddedFg
                                    DiffLineKind.Removed -> style.diffRemovedFg
                                    DiffLineKind.HunkHeader -> style.diffHunkFg
                                    DiffLineKind.Meta -> style.textMuted
                                    DiffLineKind.Context -> style.textPrimary
                                }
                                val sign = when (row.kind) {
                                    DiffLineKind.Added -> "+"
                                    DiffLineKind.Removed -> "-"
                                    DiffLineKind.Context, DiffLineKind.HunkHeader, DiffLineKind.Meta -> " "
                                }
                                val highlightBg = when (row.kind) {
                                    DiffLineKind.Added -> style.diffAddedFg.copy(alpha = if (style.isDark) 0.28f else 0.22f)
                                    DiffLineKind.Removed -> style.diffRemovedFg.copy(alpha = if (style.isDark) 0.28f else 0.22f)
                                    DiffLineKind.Context, DiffLineKind.HunkHeader, DiffLineKind.Meta -> Color.Transparent
                                }
                                val annotated = remember(row.text, row.highlights, fg, highlightBg) {
                                    if (row.highlights.isEmpty()) {
                                        AnnotatedString(row.text)
                                    } else {
                                        buildAnnotatedString {
                                            append(row.text)
                                            for (span in row.highlights) {
                                                val s = span.start.coerceIn(0, row.text.length)
                                                val e = span.end.coerceIn(s, row.text.length)
                                                if (e > s) {
                                                    addStyle(
                                                        SpanStyle(
                                                            background = highlightBg,
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                        s,
                                                        e,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(bg)
                                        .padding(horizontal = 8.dp, vertical = 1.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = row.oldLine?.toString().orEmpty().padStart(4, ' '),
                                        style = monoStyle.copy(color = gutterColor, fontSize = (codeSize.value * 0.86f).sp),
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = row.newLine?.toString().orEmpty().padStart(4, ' '),
                                        style = monoStyle.copy(color = gutterColor, fontSize = (codeSize.value * 0.86f).sp),
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = sign,
                                        style = monoStyle.copy(color = fg, fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = annotated,
                                        style = monoStyle.copy(color = fg),
                                        softWrap = false,
                                        modifier = Modifier.widthIn(min = 240.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (tooLong) {
            HorizontalDivider(color = style.border.copy(alpha = 0.6f), thickness = 0.5.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        toggleAnchor?.invoke()
                        expanded = !expanded
                    }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (expanded) {
                        tr("收起 Diff", "Collapse diff")
                    } else {
                        tr("展开全部 ${flatRows.size} 行改动", "Show all ${flatRows.size} diff lines")
                    },
                    color = style.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

private sealed interface DiffRenderRow {
    data class HunkHeader(val header: String) : DiffRenderRow
    data class CodeLine(
        val kind: DiffLineKind,
        val text: String,
        val oldLine: Int?,
        val newLine: Int?,
        val highlights: List<WordDiffSpan>,
    ) : DiffRenderRow
}

private fun buildInlineDiffRows(hunks: List<DiffHunk>): List<DiffRenderRow> {
    val rows = ArrayList<DiffRenderRow>(64)
    for (hunk in hunks) {
        rows.add(DiffRenderRow.HunkHeader(hunk.header))
        val lines = hunk.lines
        var i = 0
        while (i < lines.size) {
            if (lines[i].kind == DiffLineKind.Removed) {
                val removedStart = i
                while (i < lines.size && lines[i].kind == DiffLineKind.Removed) i++
                val addedStart = i
                while (i < lines.size && lines[i].kind == DiffLineKind.Added) i++

                val remSlice = lines.subList(removedStart, addedStart)
                val addSlice = lines.subList(addedStart, i)
                val pairCount = minOf(remSlice.size, addSlice.size)

                val remHighlights = Array<List<WordDiffSpan>>(remSlice.size) { emptyList() }
                val addHighlights = Array<List<WordDiffSpan>>(addSlice.size) { emptyList() }
                for (k in 0 until pairCount) {
                    val (rh, ah) = WordDiff.computeInlineHighlights(remSlice[k].text, addSlice[k].text)
                    remHighlights[k] = rh
                    addHighlights[k] = ah
                }
                for (k in remSlice.indices) {
                    val l = remSlice[k]
                    rows.add(DiffRenderRow.CodeLine(l.kind, l.text, l.oldLineNumber, l.newLineNumber, remHighlights[k]))
                }
                for (k in addSlice.indices) {
                    val l = addSlice[k]
                    rows.add(DiffRenderRow.CodeLine(l.kind, l.text, l.oldLineNumber, l.newLineNumber, addHighlights[k]))
                }
            } else {
                val l = lines[i]
                rows.add(DiffRenderRow.CodeLine(l.kind, l.text, l.oldLineNumber, l.newLineNumber, emptyList()))
                i++
            }
        }
    }
    return rows
}
