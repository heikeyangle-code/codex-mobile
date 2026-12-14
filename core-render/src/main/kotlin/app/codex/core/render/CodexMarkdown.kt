package app.codex.core.render

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.MarkdownParser

/**
 * 128-entry settled AST LRU cache for zero-flicker scroll-back across long Codex threads.
 */
object MarkdownDocCache {
    private const val MAX_ENTRIES = 128
    private val flavour = GFMFlavourDescriptor()
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, ParsedMarkdownDoc>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ParsedMarkdownDoc>?): Boolean =
            size > MAX_ENTRIES
    }

    internal fun get(source: String): ParsedMarkdownDoc? = synchronized(lock) { cache[source] }

    @Suppress("DEPRECATION")
    internal fun parse(source: String, settled: Boolean = false): ParsedMarkdownDoc {
        val mathExtracted = if (settled) InlineMath.extract(source) else null
        val parseInput = mathExtracted?.markdown ?: source
        val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(parseInput)
        return ParsedMarkdownDoc(
            source = parseInput,
            root = tree,
            inlineMath = mathExtracted,
        )
    }

    internal fun getOrParseSettled(source: String): ParsedMarkdownDoc {
        synchronized(lock) { cache[source]?.let { return it } }
        val parsed = parse(source, settled = true)
        synchronized(lock) { cache[source] = parsed }
        return parsed
    }

    fun clear() {
        synchronized(lock) { cache.clear() }
    }
}

internal data class ParsedMarkdownDoc(
    val source: String,
    val root: ASTNode,
    val inlineMath: InlineMath.Extracted? = null,
)

private const val SYNC_SETTLED_CHAR_LIMIT = 2048
private const val SYNC_STREAMING_CHAR_LIMIT = 900
private val DISPLAY_MATH_REGEX = Regex("^\\$\\$\\s*\\n([\\s\\S]+?)\\n\\s*\\$\\$$")
private val INLINE_DISPLAY_MATH_REGEX = Regex("^\\$\\$(.+?)\\$\\$$")
private val GFM_ALERT_REGEX = Regex("^\\s*\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\\]\\s*", RegexOption.IGNORE_CASE)

/**
 * Dual-path zero-flash GFM Markdown composable driven exclusively by [LocalRenderStyle].
 *
 * - Settled short/cached messages parse synchronously on frame 0 (no 0-height collapse).
 * - Long or streaming replies parse off-main via a stable conflated channel while keeping
 *   `retainedDoc` visible across sync->async transitions (zero raw-markdown flash).
 * - Renders GFM tables, task lists, full-height blockquotes + GFM alerts, clickable links,
 *   inline & display LaTeX math, Mermaid 12 diagrams, CSV tables, JSON trees, and collapsible code blocks.
 * - Never throttles streaming deltas; never uses `BoxWithConstraints` or `SubcomposeLayout`.
 */
@Composable
fun CodexMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    selectable: Boolean = true,
    style: RenderStyle = LocalRenderStyle.current,
) {
    val effectiveSource = remember(markdown, streaming) {
        if (streaming) withStreamingCursor(markdown) else markdown
    }
    val cached = remember(effectiveSource, streaming) {
        if (!streaming) MarkdownDocCache.get(effectiveSource) else null
    }
    val canSyncParse = cached != null ||
        (!streaming && effectiveSource.length <= SYNC_SETTLED_CHAR_LIMIT) ||
        (streaming && effectiveSource.length <= SYNC_STREAMING_CHAR_LIMIT)

    // Keep one stable channel across sync->async transitions so growing streaming messages
    // never lose their async worker when crossing SYNC_STREAMING_CHAR_LIMIT.
    val parseChannel = remember { Channel<Pair<String, Boolean>>(Channel.CONFLATED) }
    var retainedDoc by remember {
        mutableStateOf(
            cached ?: if (canSyncParse) {
                if (streaming) MarkdownDocCache.parse(effectiveSource, settled = false)
                else MarkdownDocCache.getOrParseSettled(effectiveSource)
            } else {
                null
            },
        )
    }

    LaunchedEffect(parseChannel) {
        for ((src, isStreaming) in parseChannel) {
            val parsed = withContext(Dispatchers.Default) {
                if (isStreaming) MarkdownDocCache.parse(src, settled = false)
                else MarkdownDocCache.getOrParseSettled(src)
            }
            retainedDoc = parsed
        }
    }

    if (canSyncParse) {
        val immediate = cached ?: remember(effectiveSource, streaming) {
            if (streaming) MarkdownDocCache.parse(effectiveSource, settled = false)
            else MarkdownDocCache.getOrParseSettled(effectiveSource)
        }
        retainedDoc = immediate
    } else {
        parseChannel.trySend(effectiveSource to streaming)
    }

    val linkHandler = LocalCodexLinkHandler.current
    val doc = retainedDoc
    val content: @Composable () -> Unit = {
        if (doc == null) {
            Text(
                text = effectiveSource,
                color = style.textPrimary,
                style = TextStyle(
                    fontFamily = style.bodyFontFamily,
                    fontSize = style.bodyFontSize,
                    lineHeight = style.bodyLineHeight,
                ),
                modifier = modifier,
            )
        } else {
            Column(
                modifier = modifier,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val children = doc.root.children.filterNot { it.type == MarkdownTokenTypes.EOL }
                children.forEach { child ->
                    RenderBlockNode(
                        node = child,
                        source = doc.source,
                        inlineMath = doc.inlineMath,
                        style = style,
                        streaming = streaming,
                        linkHandler = linkHandler,
                    )
                }
            }
        }
    }

    if (selectable && !streaming) {
        SelectionContainer { content() }
    } else {
        content()
    }
}

@Composable
private fun RenderBlockNode(
    node: ASTNode,
    source: String,
    inlineMath: InlineMath.Extracted?,
    style: RenderStyle,
    streaming: Boolean,
    linkHandler: ((String) -> Unit)?,
) {
    when (node.type) {
        MarkdownElementTypes.ATX_1,
        MarkdownElementTypes.ATX_2,
        MarkdownElementTypes.ATX_3,
        MarkdownElementTypes.ATX_4,
        MarkdownElementTypes.ATX_5,
        MarkdownElementTypes.ATX_6,
        -> {
            val level = when (node.type) {
                MarkdownElementTypes.ATX_1 -> 1
                MarkdownElementTypes.ATX_2 -> 2
                MarkdownElementTypes.ATX_3 -> 3
                MarkdownElementTypes.ATX_4 -> 4
                MarkdownElementTypes.ATX_5 -> 5
                else -> 6
            }
            val size = when (level) {
                1 -> 20.sp
                2 -> 17.5.sp
                3 -> 15.5.sp
                else -> 14.5.sp
            }
            val contentNode = node.children.firstOrNull { it.type == MarkdownTokenTypes.ATX_CONTENT } ?: node
            val text = buildInlineAnnotated(contentNode, source, inlineMath, style, linkHandler)
            Text(
                text = text,
                color = style.textPrimary,
                style = TextStyle(
                    fontFamily = style.bodyFontFamily,
                    fontSize = size,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = (size.value + 7f).sp,
                ),
                modifier = Modifier.padding(top = if (level <= 2) 4.dp else 2.dp),
            )
        }

        MarkdownElementTypes.PARAGRAPH -> {
            val rawPara = source.substring(node.startOffset, node.endOffset).trim()
            if (!streaming) {
                val blockTex = DISPLAY_MATH_REGEX.matchEntire(rawPara)?.groupValues?.getOrNull(1)?.trim()
                    ?: INLINE_DISPLAY_MATH_REGEX.matchEntire(rawPara)?.groupValues?.getOrNull(1)?.trim()
                if (!blockTex.isNullOrBlank()) {
                    CodexDisplayMathBlock(tex = blockTex, style = style)
                    return
                }
            }
            val text = buildInlineAnnotated(node, source, inlineMath, style, linkHandler)
            Text(
                text = text,
                color = style.textPrimary,
                style = TextStyle(
                    fontFamily = style.bodyFontFamily,
                    fontSize = style.bodyFontSize,
                    lineHeight = style.bodyLineHeight,
                ),
            )
        }

        MarkdownElementTypes.CODE_FENCE -> {
            val lang = node.children
                .firstOrNull { it.type == MarkdownTokenTypes.FENCE_LANG }
                ?.let { source.substring(it.startOffset, it.endOffset).trim() }
                .orEmpty()
            val hasClosingFence = node.children.any { it.type == MarkdownTokenTypes.CODE_FENCE_END }
            val code = extractCodeFenceBody(node, source)
            CodexRichFenceBlock(
                code = code,
                rawInfo = lang,
                settled = !streaming || hasClosingFence,
                style = style,
            )
        }

        MarkdownElementTypes.CODE_BLOCK -> {
            val code = source.substring(node.startOffset, node.endOffset).trimEnd()
            CodexCodeBlock(code = code, language = "", style = style, streaming = streaming)
        }

        MarkdownElementTypes.BLOCK_QUOTE -> {
            val rawQuote = source.substring(node.startOffset, node.endOffset)
            val alertKind = GFM_ALERT_REGEX.find(rawQuote.removePrefix(">").trimStart())
                ?.groupValues?.getOrNull(1)?.uppercase()
            val barColor = when (alertKind) {
                "NOTE" -> style.accent
                "TIP" -> style.diffAddedFg
                "IMPORTANT" -> Color(0xFFA78BFA)
                "WARNING" -> Color(0xFFF59E0B)
                "CAUTION" -> style.diffRemovedFg
                else -> style.blockquoteBar
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val barWidthPx = 2.5.dp.toPx()
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(0f, 2.dp.toPx()),
                            size = Size(barWidthPx, (size.height - 4.dp.toPx()).coerceAtLeast(8f)),
                            cornerRadius = CornerRadius(barWidthPx, barWidthPx),
                        )
                    }
                    .padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (alertKind != null) {
                    Text(
                        text = alertKind,
                        color = barColor,
                        style = TextStyle(
                            fontFamily = style.monoFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                node.children
                    .filterNot { it.type == MarkdownTokenTypes.BLOCK_QUOTE || it.type == MarkdownTokenTypes.EOL }
                    .forEach { child ->
                        RenderBlockNode(child, source, inlineMath, style, streaming, linkHandler)
                    }
            }
        }

        GFMElementTypes.TABLE -> {
            RenderGfmTable(
                node = node,
                source = source,
                inlineMath = inlineMath,
                style = style,
                linkHandler = linkHandler,
            )
        }

        MarkdownElementTypes.UNORDERED_LIST,
        MarkdownElementTypes.ORDERED_LIST,
        -> {
            val ordered = node.type == MarkdownElementTypes.ORDERED_LIST
            var index = 1
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                node.children.filter { it.type == MarkdownElementTypes.LIST_ITEM }.forEach { item ->
                    val checkNode = item.children.firstOrNull { it.type == GFMTokenTypes.CHECK_BOX }
                    val checkText = checkNode?.let { source.substring(it.startOffset, it.endOffset) }
                    val isChecked = checkText?.contains('x', ignoreCase = true) == true
                    val bullet = if (ordered) "${index++}." else "•"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        if (checkNode != null) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 4.dp, end = 8.dp)
                                    .size(15.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isChecked) style.accent else Color.Transparent)
                                    .border(
                                        width = 1.dp,
                                        color = if (isChecked) style.accent else style.textMuted,
                                        shape = RoundedCornerShape(4.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isChecked) {
                                    Icon(
                                        imageVector = Lucide.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(10.dp),
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = bullet,
                                color = style.textSecondary,
                                style = TextStyle(
                                    fontFamily = style.bodyFontFamily,
                                    fontSize = style.bodyFontSize,
                                    lineHeight = style.bodyLineHeight,
                                ),
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            item.children
                                .filterNot {
                                    it.type == MarkdownTokenTypes.LIST_BULLET ||
                                        it.type == MarkdownTokenTypes.LIST_NUMBER ||
                                        it.type == GFMTokenTypes.CHECK_BOX ||
                                        it.type == MarkdownTokenTypes.EOL
                                }
                                .forEach { child ->
                                    RenderBlockNode(child, source, inlineMath, style, streaming, linkHandler)
                                }
                        }
                    }
                }
            }
        }

        MarkdownTokenTypes.HORIZONTAL_RULE -> {
            HorizontalDivider(color = style.border, thickness = 0.75.dp)
        }

        else -> {
            val raw = source.substring(node.startOffset, node.endOffset).trim()
            if (raw.isNotEmpty()) {
                val resolved = if (inlineMath != null && raw.contains(inlineMath.markerPrefix)) {
                    InlineMath.resolveToUnicode(raw, inlineMath)
                } else {
                    raw
                }
                Text(
                    text = resolved,
                    color = style.textPrimary,
                    style = TextStyle(
                        fontFamily = style.bodyFontFamily,
                        fontSize = style.bodyFontSize,
                        lineHeight = style.bodyLineHeight,
                    ),
                )
            }
        }
    }
}

@Composable
private fun RenderGfmTable(
    node: ASTNode,
    source: String,
    inlineMath: InlineMath.Extracted?,
    style: RenderStyle,
    linkHandler: ((String) -> Unit)?,
) {
    val headerNode = node.children.firstOrNull { it.type == GFMElementTypes.HEADER }
    val separatorNode = node.children.firstOrNull { it.type == GFMTokenTypes.TABLE_SEPARATOR }
    val rowNodes = node.children.filter { it.type == GFMElementTypes.ROW }
    val alignments = remember(separatorNode, source) {
        separatorNode?.let { parseTableAlignments(source.substring(it.startOffset, it.endOffset)) }.orEmpty()
    }
    val headerCells = headerNode?.children?.filter { it.type == GFMTokenTypes.CELL }.orEmpty()
    val bodyRows = rowNodes.map { r -> r.children.filter { it.type == GFMTokenTypes.CELL } }
    val colCount = maxOf(headerCells.size, bodyRows.maxOfOrNull { it.size } ?: 0)
    if (colCount == 0) return

    val availableDp = (LocalConfiguration.current.screenWidthDp - 44).coerceAtLeast(240).toFloat()
    val colWidths = remember(node, source, availableDp) {
        val widths = MutableList(colCount) { 2 }
        fun measureRow(cells: List<ASTNode>) {
            cells.forEachIndexed { idx, cell ->
                if (idx < widths.size) {
                    val raw = source.substring(cell.startOffset, cell.endOffset)
                    widths[idx] = maxOf(widths[idx], estimateTableCellDisplayChars(raw, inlineMath))
                }
            }
        }
        measureRow(headerCells)
        bodyRows.forEach { measureRow(it) }
        computePiTableColumnWidthsDp(widths, availableDp = availableDp)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.codeRadius))
            .background(style.surfaceCode)
            .border(0.75.dp, style.border, RoundedCornerShape(style.codeRadius))
            .horizontalScroll(rememberScrollState()),
    ) {
        if (headerCells.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .background(style.surfaceElevated)
                    .padding(vertical = 8.dp),
            ) {
                for (c in 0 until colCount) {
                    val cell = headerCells.getOrNull(c)
                    val align = alignments.getOrNull(c).toTextAlign()
                    val annotated = if (cell != null) {
                        buildInlineAnnotated(cell, source, inlineMath, style, linkHandler, trimWhitespace = true)
                    } else {
                        AnnotatedString("")
                    }
                    Text(
                        text = annotated,
                        color = style.textPrimary,
                        textAlign = align,
                        style = TextStyle(
                            fontFamily = style.bodyFontFamily,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 19.sp,
                        ),
                        modifier = Modifier
                            .width(colWidths[c].dp)
                            .padding(horizontal = 10.dp),
                    )
                }
            }
            HorizontalDivider(color = style.border, thickness = 0.75.dp)
        }
        bodyRows.forEachIndexed { rIdx, cells ->
            Row(
                modifier = Modifier
                    .background(if (rIdx % 2 == 1) style.surfaceElevated.copy(alpha = 0.35f) else Color.Transparent)
                    .padding(vertical = 7.dp),
            ) {
                for (c in 0 until colCount) {
                    val cell = cells.getOrNull(c)
                    val align = alignments.getOrNull(c).toTextAlign()
                    val annotated = if (cell != null) {
                        buildInlineAnnotated(cell, source, inlineMath, style, linkHandler, trimWhitespace = true)
                    } else {
                        AnnotatedString("")
                    }
                    Text(
                        text = annotated,
                        color = style.textPrimary,
                        textAlign = align,
                        style = TextStyle(
                            fontFamily = style.bodyFontFamily,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        ),
                        modifier = Modifier
                            .width(colWidths[c].dp)
                            .padding(horizontal = 10.dp),
                    )
                }
            }
            if (rIdx < bodyRows.lastIndex) {
                HorizontalDivider(color = style.border.copy(alpha = 0.55f), thickness = 0.5.dp)
            }
        }
    }
}

private fun PiTableAlign?.toTextAlign(): TextAlign = when (this) {
    PiTableAlign.Center -> TextAlign.Center
    PiTableAlign.Right -> TextAlign.End
    else -> TextAlign.Start
}

@Suppress("DEPRECATION")
@Composable
fun CodexCodeBlock(
    code: String,
    language: String,
    style: RenderStyle = LocalRenderStyle.current,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
) {
    val clipboard = LocalClipboardManager.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var copied by remember(code) { mutableStateOf(false) }
    val lineCount = remember(code) { if (code.isEmpty()) 0 else code.count { it == '\n' } + 1 }
    val collapsible = !streaming && lineCount > 24
    var collapsed by remember(code) { mutableStateOf(false) }
    val displayCode = remember(code, collapsed) {
        if (!collapsed) code else code.lineSequence().take(12).joinToString("\n")
    }
    val highlighted = remember(displayCode, language, style.isDark, style.syntax) {
        CodeHighlightCache.highlight(displayCode, language, style.syntax, style.isDark)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.codeRadius))
            .background(style.surfaceCode)
            .border(0.75.dp, style.border, RoundedCornerShape(style.codeRadius)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(style.surfaceElevated)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = language.ifBlank { tr("代码", "Code") },
                    color = style.textSecondary,
                    style = TextStyle(
                        fontFamily = style.monoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                if (lineCount > 1) {
                    Text(
                        text = "$lineCount ${tr("行", "lines")}",
                        color = style.textMuted,
                        style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 10.sp),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (collapsible) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                toggleAnchor?.invoke()
                                collapsed = !collapsed
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = if (collapsed) Lucide.ChevronDown else Lucide.ChevronUp,
                            contentDescription = null,
                            tint = style.textMuted,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (collapsed) tr("展开", "Expand") else tr("收起", "Collapse"),
                            color = style.textMuted,
                            style = TextStyle(fontSize = 11.sp),
                        )
                    }
                }
                CompactCopyAction(copied = copied, style = style) {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(12.dp),
        ) {
            Text(
                text = highlighted,
                color = style.syntax.plain,
                style = TextStyle(
                    fontFamily = style.monoFontFamily,
                    fontSize = style.codeFontSize,
                    lineHeight = style.codeLineHeight,
                ),
            )
        }
    }
}

private fun extractCodeFenceBody(node: ASTNode, source: String): String {
    val lines = node.children
        .filter { it.type == MarkdownTokenTypes.CODE_FENCE_CONTENT || it.type == MarkdownTokenTypes.EOL }
        .joinToString("") { source.substring(it.startOffset, it.endOffset) }
    return lines.trim('\n')
}

private fun buildInlineAnnotated(
    node: ASTNode,
    source: String,
    inlineMath: InlineMath.Extracted?,
    style: RenderStyle,
    linkHandler: ((String) -> Unit)?,
    trimWhitespace: Boolean = false,
): AnnotatedString {
    val rawBuilt = buildAnnotatedString {
        appendInlineNode(node, source, inlineMath, style, linkHandler)
    }
    if (!trimWhitespace) return rawBuilt
    val str = rawBuilt.text
    val start = str.indexOfFirst { !it.isWhitespace() }
    if (start < 0) return AnnotatedString("")
    val end = str.indexOfLast { !it.isWhitespace() } + 1
    return rawBuilt.subSequence(start, end)
}

private fun AnnotatedString.Builder.appendInlineNode(
    node: ASTNode,
    source: String,
    inlineMath: InlineMath.Extracted?,
    style: RenderStyle,
    linkHandler: ((String) -> Unit)?,
) {
    when (node.type) {
        MarkdownElementTypes.STRONG -> {
            pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
            node.children
                .filterNot { it.type == MarkdownTokenTypes.EMPH }
                .forEach { appendInlineNode(it, source, inlineMath, style, linkHandler) }
            pop()
        }

        MarkdownElementTypes.EMPH -> {
            pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
            node.children
                .filterNot { it.type == MarkdownTokenTypes.EMPH }
                .forEach { appendInlineNode(it, source, inlineMath, style, linkHandler) }
            pop()
        }

        GFMElementTypes.STRIKETHROUGH -> {
            pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = style.textMuted))
            node.children
                .filterNot { it.type == GFMTokenTypes.TILDE }
                .forEach { appendInlineNode(it, source, inlineMath, style, linkHandler) }
            pop()
        }

        MarkdownElementTypes.CODE_SPAN -> {
            val raw = source.substring(node.startOffset, node.endOffset).trim('`')
            pushStyle(
                SpanStyle(
                    fontFamily = style.monoFontFamily,
                    fontSize = style.codeFontSize,
                    background = style.surfaceCode,
                    color = style.accent,
                ),
            )
            append(" $raw ")
            pop()
        }

        MarkdownElementTypes.INLINE_LINK -> {
            val labelNode = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
            val destNode = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
            val label = labelNode?.let { source.substring(it.startOffset, it.endOffset).trim('[', ']') }
                ?: source.substring(node.startOffset, node.endOffset)
            val dest = destNode?.let { source.substring(it.startOffset, it.endOffset).trim('<', '>') } ?: label
            appendClickableLink(label, dest, style, linkHandler)
        }

        GFMTokenTypes.GFM_AUTOLINK -> {
            val url = source.substring(node.startOffset, node.endOffset)
            appendClickableLink(url, url, style, linkHandler)
        }

        else -> {
            if (node.children.isEmpty()) {
                val slice = source.substring(node.startOffset, node.endOffset)
                val resolved = if (inlineMath != null && slice.contains(inlineMath.markerPrefix)) {
                    InlineMath.resolveToUnicode(slice, inlineMath)
                } else {
                    slice
                }
                appendTextWithCursorTint(resolved, style)
            } else {
                node.children.forEach { appendInlineNode(it, source, inlineMath, style, linkHandler) }
            }
        }
    }
}

private fun AnnotatedString.Builder.appendClickableLink(
    label: String,
    target: String,
    style: RenderStyle,
    linkHandler: ((String) -> Unit)?,
) {
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = style.link,
            textDecoration = TextDecoration.Underline,
        ),
    )
    if (linkHandler != null) {
        pushLink(
            LinkAnnotation.Clickable(
                tag = target,
                styles = linkStyles,
                linkInteractionListener = { linkHandler(target) },
            ),
        )
        append(label)
        pop()
    } else {
        pushStyle(SpanStyle(color = style.link, textDecoration = TextDecoration.Underline))
        append(label)
        pop()
    }
}

private fun AnnotatedString.Builder.appendTextWithCursorTint(text: String, style: RenderStyle) {
    val cursorIdx = text.indexOf(STREAMING_CURSOR)
    if (cursorIdx < 0) {
        append(text)
        return
    }
    if (cursorIdx > 0) append(text.substring(0, cursorIdx))
    pushStyle(SpanStyle(color = style.accent))
    append(STREAMING_CURSOR)
    pop()
    val after = cursorIdx + STREAMING_CURSOR.length
    if (after < text.length) append(text.substring(after))
}
