package app.codex.core.render

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.rich.html.HtmlPolicy
import app.codex.core.render.rich.html.HtmlPolicyResult
import app.codex.core.render.rich.html.splitHtmlSvg
import app.codex.core.render.rich.svg.SvgSanitizeResult
import app.codex.core.render.rich.svg.SvgSanitizer
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Expand
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Lucide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Sanitized native SVG block powered by [SvgSanitizer] + AndroidSVG + [RichBitmapCache]
 * + [RichBlockHeightCache] + [compensateHeightAboveViewport] + tap-to-zoom [RichMediaLightboxDialog].
 */
@Composable
internal fun CodexSvgBlock(
    source: String,
    style: RenderStyle,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val targetWidthPx = remember(screenWidthDp, density) {
        with(density) { (screenWidthDp - 48).coerceAtLeast(220).dp.roundToPx() }
    }
    val cacheKey = remember(source, targetWidthPx, style.isDark) {
        "svg|${style.isDark}|$targetWidthPx|${source.hashCode()}|${source.length}"
    }
    val rememberedHeightDp = remember(cacheKey) { RichBlockHeightCache.get(cacheKey) }
    val initialBitmap = remember(cacheKey) { RichBitmapCache.get(cacheKey) }

    var bitmap by remember(cacheKey) { mutableStateOf<Bitmap?>(initialBitmap) }
    var failed by remember(cacheKey) { mutableStateOf(false) }
    var showSource by remember(cacheKey) { mutableStateOf(false) }
    var showLightbox by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val toggleAnchor = LocalRowToggleAnchor.current

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }

    LaunchedEffect(cacheKey) {
        if (bitmap != null) return@LaunchedEffect
        val sanitized = withContext(Dispatchers.Default) {
            SvgSanitizer.sanitize(source)
        }
        when (sanitized) {
            is SvgSanitizeResult.Ok -> {
                val bmp = withContext(Dispatchers.Default) {
                    rasterizeSvgString(sanitized.svg, targetWidthPx, density.density)
                }
                if (bmp != null) {
                    RichBitmapCache.put(cacheKey, bmp)
                    RichBlockHeightCache.put(cacheKey, (bmp.height / density.density).coerceIn(48f, 440f))
                    bitmap = bmp
                } else {
                    failed = true
                }
            }
            is SvgSanitizeResult.Rejected -> failed = true
        }
    }

    if (showLightbox && bitmap != null) {
        RichMediaLightboxDialog(
            title = "SVG",
            bitmap = bitmap!!,
            initialDarkCanvas = style.isDark,
            onDismiss = { showLightbox = false },
        )
    }

    val shape = RoundedCornerShape(style.codeRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .compensateHeightAboveViewport(cacheKey)
            .clip(shape)
            .background(style.surfaceCode)
            .border(0.75.dp, style.border, shape),
    ) {
        DisableSelection {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(style.surfaceElevated.copy(alpha = 0.78f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.FileCode2, null, tint = style.accent, modifier = Modifier.size(13.dp))
                Text(
                    text = "SVG",
                    color = style.textSecondary,
                    fontFamily = style.monoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                if (bitmap != null && !showSource) {
                    Icon(
                        imageVector = Lucide.Expand,
                        contentDescription = tr("放大查看", "Zoom"),
                        tint = style.textMuted,
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { showLightbox = true },
                    )
                }
                Text(
                    text = if (showSource) tr("视图", "Render") else tr("源码", "Source"),
                    color = style.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .clickable {
                            toggleAnchor?.invoke()
                            showSource = !showSource
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Icon(
                    imageVector = if (copied) Lucide.Check else Lucide.Copy,
                    contentDescription = tr("复制 SVG", "Copy SVG"),
                    tint = if (copied) style.successColor else style.textMuted,
                    modifier = Modifier
                        .size(13.dp)
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("codex-svg", source))
                            copied = true
                        },
                )
            }
        }
        HorizontalDivider(color = style.border.copy(alpha = 0.7f), thickness = 0.5.dp)

        when {
            showSource || failed -> {
                CodexCodeBlock(code = source, language = "xml", style = style, streaming = false)
            }
            bitmap != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLightbox = true }
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = remember(bitmap) { bitmap!!.asImageBitmap() },
                        contentDescription = "SVG",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((rememberedHeightDp ?: 120f).dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tr("正在渲染矢量图…", "Rendering SVG…"),
                        color = style.textMuted,
                        fontSize = 11.5.sp,
                    )
                }
            }
        }
    }
}

/**
 * Safe native Compose HTML block renderer:
 * - Splits embedded `<svg>...</svg>` segments to [CodexSvgBlock] via [splitHtmlSvg]
 * - Sanitizes HTML segments through [HtmlPolicy.sanitize] (zero scripts/iframes/forms/JS URLs)
 * - Renders `<details>/<summary>`, `<table>`, `<ul>/<ol>`, `<blockquote>`, `<pre>`, `<kbd>`,
 *   `<mark>`, `<hr>`, headings, links, and inline formatting natively in Compose with zero WebView.
 */
@Composable
internal fun CodexHtmlBlock(
    html: String,
    style: RenderStyle,
    settled: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!settled) {
        CodexCodeBlock(code = html, language = "html", style = style, streaming = true, modifier = modifier)
        return
    }
    val parts = remember(html) { splitHtmlSvg(html) }
    val linkHandler = LocalCodexLinkHandler.current

    if (parts != null) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (part in parts) {
                if (part.svg) {
                    CodexSvgBlock(source = part.text, style = style)
                } else if (part.text.isNotBlank()) {
                    RenderSanitizedHtmlFragment(
                        html = part.text,
                        style = style,
                        onOpenLink = linkHandler,
                    )
                }
            }
        }
    } else {
        RenderSanitizedHtmlFragment(
            html = html,
            style = style,
            onOpenLink = linkHandler,
            modifier = modifier,
        )
    }
}

@Composable
private fun RenderSanitizedHtmlFragment(
    html: String,
    style: RenderStyle,
    onOpenLink: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val sanitized = remember(html) { HtmlPolicy.sanitize(html) }
    val body = remember(sanitized) {
        when (sanitized) {
            is HtmlPolicyResult.Ok -> runCatching { Jsoup.parseBodyFragment(sanitized.cleanedHtml).body() }.getOrNull()
            is HtmlPolicyResult.Rejected -> null
        }
    }
    if (body == null || body.childNodeSize() == 0) {
        CodexCodeBlock(code = html, language = "html", style = style, streaming = false, modifier = modifier)
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        RenderHtmlChildren(body.childNodes(), style = style, onOpenLink = onOpenLink)
    }
}

@Composable
private fun RenderHtmlChildren(
    nodes: List<Node>,
    style: RenderStyle,
    onOpenLink: ((String) -> Unit)?,
) {
    val inlineBuf = ArrayList<Node>()

    @Composable
    fun flushInline() {
        if (inlineBuf.isEmpty()) return
        val snapshot = inlineBuf.toList()
        inlineBuf.clear()
        val annotated = remember(snapshot, style) {
            buildAnnotatedString {
                for (n in snapshot) {
                    appendHtmlInlineNode(n, style, onOpenLink)
                }
            }
        }
        if (annotated.text.isNotBlank()) {
            Text(
                text = annotated,
                style = TextStyle(
                    color = style.textPrimary,
                    fontFamily = style.bodyFontFamily,
                    fontSize = style.bodyFontSize,
                    lineHeight = style.bodyLineHeight,
                ),
            )
        }
    }

    for (node in nodes) {
        if (node is Element && node.tagName().lowercase() in HTML_BLOCK_RENDER_TAGS) {
            flushInline()
            RenderHtmlBlockElement(node, style, onOpenLink)
        } else {
            inlineBuf.add(node)
        }
    }
    flushInline()
}

private val HTML_BLOCK_RENDER_TAGS = setOf(
    "div", "p", "details", "blockquote", "ul", "ol", "table", "pre", "hr", "figure", "figcaption",
)

@Composable
private fun RenderHtmlBlockElement(
    el: Element,
    style: RenderStyle,
    onOpenLink: ((String) -> Unit)?,
) {
    val toggleAnchor = LocalRowToggleAnchor.current
    when (el.tagName().lowercase()) {
        "hr" -> {
            HorizontalDivider(
                color = style.border.copy(alpha = 0.75f),
                thickness = 0.75.dp,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        "pre" -> {
            CodexCodeBlock(
                code = el.wholeText().trimEnd('\n'),
                language = "",
                style = style,
                streaming = false,
            )
        }
        "details" -> {
            val summaryEl = el.children().firstOrNull { it.tagName().equals("summary", ignoreCase = true) }
            val summaryText = summaryEl?.text()?.takeIf { it.isNotBlank() } ?: tr("详细信息", "Details")
            val bodyNodes = el.childNodes().filter { it !== summaryEl }
            var open by remember(summaryText, el.hasAttr("open")) { mutableStateOf(el.hasAttr("open")) }
            val shape = RoundedCornerShape(style.codeRadius)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(style.surfaceElevated.copy(alpha = 0.55f))
                    .border(0.75.dp, style.border, shape),
            ) {
                DisableSelection {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                toggleAnchor?.invoke()
                                open = !open
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                            contentDescription = null,
                            tint = style.textMuted,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = summaryText,
                            color = style.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (open && bodyNodes.isNotEmpty()) {
                    HorizontalDivider(color = style.border.copy(alpha = 0.6f), thickness = 0.5.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RenderHtmlChildren(bodyNodes, style, onOpenLink)
                    }
                }
            }
        }
        "blockquote" -> {
            val shape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .clip(shape)
                    .background(style.surfaceElevated.copy(alpha = 0.45f)),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .background(style.blockquoteBar),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RenderHtmlChildren(el.childNodes(), style.copy(textPrimary = style.textSecondary), onOpenLink)
                }
            }
        }
        "ul", "ol" -> {
            val ordered = el.tagName().equals("ol", ignoreCase = true)
            val items = el.children().filter { it.tagName().equals("li", ignoreCase = true) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items.forEachIndexed { idx, li ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (ordered) "${idx + 1}." else "•",
                            color = style.textSecondary,
                            fontSize = style.bodyFontSize,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            RenderHtmlChildren(li.childNodes(), style, onOpenLink)
                        }
                    }
                }
            }
        }
        "table" -> {
            val rows = el.select("tr")
            if (rows.isEmpty()) return
            val shape = RoundedCornerShape(style.codeRadius)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(style.surface)
                    .border(0.75.dp, style.border, shape)
                    .horizontalScrollAxisLock()
                    .horizontalScroll(rememberScrollState()),
            ) {
                Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                    rows.forEachIndexed { rIdx, trEl ->
                        val cells = trEl.children().filter {
                            it.tagName().equals("th", ignoreCase = true) ||
                                it.tagName().equals("td", ignoreCase = true)
                        }
                        if (cells.isEmpty()) return@forEachIndexed
                        val isHeader = cells.all { it.tagName().equals("th", ignoreCase = true) }
                        if (rIdx > 0) {
                            HorizontalDivider(color = style.border.copy(alpha = 0.5f), thickness = 0.5.dp)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    when {
                                        isHeader -> style.surfaceElevated
                                        rIdx % 2 == 0 -> style.surfaceElevated.copy(alpha = 0.35f)
                                        else -> Color.Transparent
                                    },
                                ),
                        ) {
                            for (cell in cells) {
                                Box(
                                    modifier = Modifier
                                        .width(140.dp)
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = cell.text().trim(),
                                        color = style.textPrimary,
                                        fontSize = (style.bodyFontSize.value * 0.86f).sp,
                                        fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        "figcaption" -> {
            Text(
                text = el.text().trim(),
                color = style.textMuted,
                fontSize = 12.sp,
                fontStyle = FontStyle.Italic,
            )
        }
        else -> {
            RenderHtmlChildren(el.childNodes(), style, onOpenLink)
        }
    }
}

private fun AnnotatedString.Builder.appendHtmlInlineNode(
    node: Node,
    style: RenderStyle,
    onOpenLink: ((String) -> Unit)?,
) {
    when (node) {
        is TextNode -> append(node.text())
        is Element -> {
            val tag = node.tagName().lowercase()
            if (tag == "br") {
                append('\n')
                return
            }
            val start = length
            for (child in node.childNodes()) {
                appendHtmlInlineNode(child, style, onOpenLink)
            }
            val end = length
            if (end <= start) return
            when (tag) {
                "strong", "b" -> addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, end)
                "em", "i" -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
                "del", "s" -> addStyle(
                    SpanStyle(textDecoration = TextDecoration.LineThrough, color = style.textMuted),
                    start,
                    end,
                )
                "u" -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), start, end)
                "mark" -> addStyle(
                    SpanStyle(
                        background = style.warningColor.copy(alpha = if (style.isDark) 0.28f else 0.22f),
                        color = style.textPrimary,
                    ),
                    start,
                    end,
                )
                "code" -> addStyle(
                    SpanStyle(
                        fontFamily = style.monoFontFamily,
                        fontSize = (style.bodyFontSize.value * 0.87f).sp,
                        background = style.surfaceElevated,
                    ),
                    start,
                    end,
                )
                "kbd" -> addStyle(
                    SpanStyle(
                        fontFamily = style.monoFontFamily,
                        fontSize = (style.bodyFontSize.value * 0.82f).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = style.textPrimary,
                        background = style.surfaceElevated,
                    ),
                    start,
                    end,
                )
                "sup" -> addStyle(
                    SpanStyle(
                        baselineShift = BaselineShift.Superscript,
                        fontSize = (style.bodyFontSize.value * 0.74f).sp,
                    ),
                    start,
                    end,
                )
                "sub" -> addStyle(
                    SpanStyle(
                        baselineShift = BaselineShift.Subscript,
                        fontSize = (style.bodyFontSize.value * 0.74f).sp,
                    ),
                    start,
                    end,
                )
                "a" -> {
                    val href = node.attr("href")
                    if (href.isNotBlank()) {
                        val linkStyle = TextLinkStyles(
                            style = SpanStyle(color = style.link, textDecoration = TextDecoration.Underline),
                        )
                        if (onOpenLink != null) {
                            addLink(
                                LinkAnnotation.Clickable(
                                    tag = "html_link",
                                    styles = linkStyle,
                                    linkInteractionListener = { onOpenLink(href) },
                                ),
                                start = start,
                                end = end,
                            )
                        } else {
                            addLink(LinkAnnotation.Url(href, linkStyle), start, end)
                        }
                    }
                }
            }
        }
    }
}
