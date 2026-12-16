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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Hash
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.WrapText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.MarkdownParser

private val CodexLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

/**
 * Bounded LRU cache of parsed GFM Markdown ASTs + extracted inline math tables.
 * Keyed by `(source, extractMath)` so each settled block parses at most once per session.
 */
object MarkdownDocCache {
    private const val MAX_ENTRIES = 160
    private val flavour = GFMFlavourDescriptor()
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, ParsedMarkdownDoc>(96, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ParsedMarkdownDoc>?): Boolean =
            size > MAX_ENTRIES
    }

    internal fun peek(markdown: String, extractMath: Boolean): ParsedMarkdownDoc? {
        val key = "$extractMath|${markdown.hashCode()}|${markdown.length}"
        return synchronized(lock) {
            cache[key]?.takeIf { it.rawInput == markdown }
        }
    }

    internal fun parse(markdown: String, extractMath: Boolean): ParsedMarkdownDoc {
        val key = "$extractMath|${markdown.hashCode()}|${markdown.length}"
        synchronized(lock) {
            cache[key]?.takeIf { it.rawInput == markdown }?.let { return it }
        }
        val mathResult = if (extractMath) InlineMath.extract(markdown) else null
        val parseInput = mathResult?.markdown ?: markdown
        val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(parseInput)
        val doc = ParsedMarkdownDoc(
            rawInput = markdown,
            parseInput = parseInput,
            root = tree,
            mathExtracted = mathResult,
        )
        synchronized(lock) {
            cache[key] = doc
        }
        return doc
    }

    fun clear() {
        synchronized(lock) { cache.clear() }
    }
}

internal data class ParsedMarkdownDoc(
    val rawInput: String,
    val parseInput: String,
    val root: ASTNode,
    val mathExtracted: InlineMath.Extracted?,
)

/**
 * Zero-flicker, incremental GFM Markdown renderer for Codex transcripts.
 *
 * Key architectural guarantees:
 * 1. **Incremental Streaming Split**: Uses [StreamingMarkdownSplitter] to freeze settled prefix
 *    blocks behind `key(slice.stableKey)` so tokens streaming into the live tail do ZERO reparsing
 *    and ZERO recomposition of earlier paragraphs, code blocks, tables, math, or Mermaid diagrams.
 * 2. **Stable SelectionContainer Tree**: Never conditionally wraps/unwraps `SelectionContainer` on
 *    `streaming` flip, completely eliminating the end-of-stream subtree teardown flash.
 * 3. **Zero LazyColumn Layout Traps**: Zero `BoxWithConstraints` or `SubcomposeLayout` anywhere.
 * 4. **Theme-Agnostic & User-Configurable**: Reads [LocalRenderStyle] and [LocalRenderConfig].
 */
@Composable
fun CodexMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    selectable: Boolean = true,
    onOpenLink: ((String) -> Unit)? = null,
) {
    val style = LocalRenderStyle.current
    val config = LocalRenderConfig.current
    val effectiveOpenLink = onOpenLink ?: LocalCodexLinkHandler.current

    if (markdown.isEmpty()) return

    val split = remember(markdown, streaming) {
        StreamingMarkdownSplitter.split(markdown, streaming)
    }

    val blockSpacing = config.paragraphSpacingDp.coerceIn(4f, 16f).dp

    val renderContent: @Composable () -> Unit = {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(blockSpacing),
        ) {
            for (slice in split.settledBlocks) {
                key(slice.stableKey) {
                    RenderMarkdownSlice(
                        raw = slice.raw,
                        streaming = false,
                        style = style,
                        config = config,
                        onOpenLink = effectiveOpenLink,
                    )
                }
            }
            if (split.activeTail.isNotBlank()) {
                val stabilized = remember(split.activeTail) {
                    StreamingMarkdownSplitter.stabilizeStreamingTail(split.activeTail)
                }
                val displayTail = remember(stabilized) {
                    withStreamingCursor(stabilized)
                }
                RenderMarkdownSlice(
                    raw = displayTail,
                    streaming = true,
                    style = style,
                    config = config,
                    onOpenLink = effectiveOpenLink,
                )
            }
        }
    }

    // Keep SelectionContainer identity 100% stable across streaming=true -> false transitions!
    if (selectable) {
        SelectionContainer { renderContent() }
    } else {
        renderContent()
    }
}

@Composable
private fun RenderMarkdownSlice(
    raw: String,
    streaming: Boolean,
    style: RenderStyle,
    config: RenderConfig,
    onOpenLink: ((String) -> Unit)?,
) {
    val extractMath = !streaming && config.enableMathRendering
    val cached = MarkdownDocCache.peek(raw, extractMath = extractMath)
    // Individual blocks are small (typically <4 KiB); parse synchronously up to 16 KiB so
    // scroll-back NEVER flashes raw unparsed markdown on Frame 0.
    val syncParse = streaming || cached != null || raw.length <= 16_384

    val doc: ParsedMarkdownDoc? = if (syncParse) {
        remember(raw, extractMath) {
            cached ?: MarkdownDocCache.parse(raw, extractMath = extractMath)
        }
    } else {
        produceState<ParsedMarkdownDoc?>(initialValue = null, raw, extractMath) {
            value = withContext(Dispatchers.Default) {
                MarkdownDocCache.parse(raw, extractMath = extractMath)
            }
        }.value
    }

    if (doc == null) {
        Text(
            text = raw,
            style = bodyTextStyle(style),
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }

    val blockSpacing = config.paragraphSpacingDp.coerceIn(4f, 16f).dp
    val children = doc.root.children.filter { it.type != MarkdownTokenTypes.EOL }
    if (children.size == 1) {
        RenderBlockNode(
            node = children[0],
            doc = doc,
            style = style,
            config = config,
            streaming = streaming,
            onOpenLink = onOpenLink,
        )
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(blockSpacing),
        ) {
            for (child in children) {
                RenderBlockNode(
                    node = child,
                    doc = doc,
                    style = style,
                    config = config,
                    streaming = streaming,
                    onOpenLink = onOpenLink,
                )
            }
        }
    }
}

private fun bodyTextStyle(style: RenderStyle): TextStyle = TextStyle(
    color = style.textPrimary,
    fontFamily = style.bodyFontFamily,
    fontSize = style.bodyFontSize,
    lineHeight = style.bodyLineHeight,
    lineHeightStyle = CodexLineHeightStyle,
)

@Composable
private fun RenderBlockNode(
    node: ASTNode,
    doc: ParsedMarkdownDoc,
    style: RenderStyle,
    config: RenderConfig,
    streaming: Boolean,
    onOpenLink: ((String) -> Unit)?,
) {
    val src = doc.parseInput
    when (node.type) {
        MarkdownElementTypes.ATX_1,
        MarkdownElementTypes.ATX_2,
        MarkdownElementTypes.ATX_3,
        MarkdownElementTypes.ATX_4,
        MarkdownElementTypes.ATX_5,
        MarkdownElementTypes.ATX_6,
        MarkdownElementTypes.SETEXT_1,
        MarkdownElementTypes.SETEXT_2,
        -> {
            val level = when (node.type) {
                MarkdownElementTypes.ATX_1, MarkdownElementTypes.SETEXT_1 -> 1
                MarkdownElementTypes.ATX_2, MarkdownElementTypes.SETEXT_2 -> 2
                MarkdownElementTypes.ATX_3 -> 3
                MarkdownElementTypes.ATX_4 -> 4
                MarkdownElementTypes.ATX_5 -> 5
                else -> 6
            }
            val contentNode = node.children.firstOrNull {
                it.type == MarkdownTokenTypes.ATX_CONTENT || it.type == MarkdownTokenTypes.SETEXT_CONTENT
            } ?: node
            val baseSp = style.bodyFontSize.value
            val (scale, topPad) = when (level) {
                1 -> 1.38f to 8.dp
                2 -> 1.24f to 7.dp
                3 -> 1.12f to 5.dp
                4 -> 1.04f to 4.dp
                else -> 0.98f to 3.dp
            }
            val fontSize = (baseSp * scale).sp
            val lineHeight = (baseSp * scale * 1.36f).sp
            val annotated = remember(contentNode.startOffset, contentNode.endOffset, src, style) {
                buildInlineAnnotated(contentNode, doc, style, onOpenLink).trimLeadingSpace()
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topPad, bottom = if (level <= 2) 2.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = annotated,
                    style = TextStyle(
                        color = if (level <= 4) style.textPrimary else style.textSecondary,
                        fontFamily = style.bodyFontFamily,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        lineHeightStyle = CodexLineHeightStyle,
                        fontWeight = if (level <= 2) FontWeight.Bold else FontWeight.SemiBold,
                        letterSpacing = if (level <= 2) (-0.25).sp else (-0.1).sp,
                    ),
                )
                if (level == 1 || level == 2) {
                    HorizontalDivider(
                        color = style.border.copy(alpha = if (level == 1) 0.72f else 0.45f),
                        thickness = 0.5.dp,
                    )
                }
            }
        }

        MarkdownElementTypes.PARAGRAPH -> {
            val rawPara = src.substring(node.startOffset, node.endOffset).trim()
            if (rawPara.isEmpty()) return

            // Display math `$$ ... $$` (including `\[ ... \]` normalized by InlineMath.extract)
            if (!streaming && config.enableMathRendering && rawPara.startsWith("$$") && rawPara.endsWith("$$") && rawPara.length > 4) {
                val inner = rawPara.removePrefix("$$").removeSuffix("$$").trim()
                if (inner.isNotBlank()) {
                    CodexDisplayMathBlock(tex = inner, style = style)
                    return
                }
            }

            // Standalone Markdown image paragraph `![alt](url)`
            val singleImg = extractStandaloneImage(node, src)
            if (singleImg != null) {
                RenderMarkdownImageChip(
                    alt = singleImg.first,
                    url = singleImg.second,
                    style = style,
                    onOpenLink = onOpenLink,
                )
                return
            }

            val annotated = remember(node.startOffset, node.endOffset, src, style, config.enableMathRendering) {
                buildInlineAnnotated(node, doc, style, onOpenLink)
            }
            if (annotated.text.isNotEmpty()) {
                Text(
                    text = annotated,
                    style = bodyTextStyle(style),
                )
            }
        }

        MarkdownElementTypes.CODE_FENCE -> {
            val lang = node.children
                .firstOrNull { it.type == MarkdownTokenTypes.FENCE_LANG }
                ?.let { src.substring(it.startOffset, it.endOffset).trim() }
                .orEmpty()
            val code = extractFenceBody(node, src)
            CodexRichFenceBlock(
                language = lang,
                code = code,
                style = style,
                streaming = streaming,
            )
        }

        MarkdownElementTypes.CODE_BLOCK -> {
            val code = src.substring(node.startOffset, node.endOffset).trimEnd('\n')
            CodexCodeBlock(code = code, language = "", style = style, streaming = streaming)
        }

        MarkdownElementTypes.HTML_BLOCK -> {
            val html = src.substring(node.startOffset, node.endOffset).trim()
            if (html.isNotBlank()) {
                CodexHtmlBlock(html = html, style = style, settled = !streaming)
            }
        }

        MarkdownElementTypes.BLOCK_QUOTE -> {
            val rawQuote = src.substring(node.startOffset, node.endOffset)
            val alertKind = detectGfmAlert(rawQuote)
            val accentColor = alertKind?.color(style) ?: style.blockquoteBar
            val containerBg = if (alertKind != null) {
                accentColor.copy(alpha = if (style.isDark) 0.11f else 0.08f)
            } else {
                style.surfaceElevated.copy(alpha = if (style.isDark) 0.42f else 0.65f)
            }
            val quoteShape = RoundedCornerShape(
                topStart = 3.dp,
                bottomStart = 3.dp,
                topEnd = 10.dp,
                bottomEnd = 10.dp,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .clip(quoteShape)
                    .background(containerBg)
                    .then(
                        if (alertKind != null) {
                            Modifier.border(0.5.dp, accentColor.copy(alpha = 0.28f), quoteShape)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(accentColor),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (alertKind != null) {
                        Text(
                            text = alertKind.label(),
                            style = TextStyle(
                                color = accentColor,
                                fontFamily = style.bodyFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.4.sp,
                            ),
                        )
                    }
                    val innerChildren = node.children.filter {
                        it.type != MarkdownTokenTypes.BLOCK_QUOTE && it.type != MarkdownTokenTypes.EOL
                    }
                    var strippedAlertMarker = false
                    for (child in innerChildren) {
                        if (alertKind != null && !strippedAlertMarker && child.type == MarkdownElementTypes.PARAGRAPH) {
                            strippedAlertMarker = true
                            val cleanedText = stripLeadingGfmAlertMarker(
                                src.substring(child.startOffset, child.endOffset),
                            )
                            if (cleanedText.isNotBlank()) {
                                val cleanedDoc = remember(cleanedText, !streaming && config.enableMathRendering) {
                                    MarkdownDocCache.parse(cleanedText, extractMath = !streaming && config.enableMathRendering)
                                }
                                val paraNode = cleanedDoc.root.children.firstOrNull {
                                    it.type == MarkdownElementTypes.PARAGRAPH
                                } ?: cleanedDoc.root
                                val annotated = remember(cleanedDoc, style) {
                                    buildInlineAnnotated(paraNode, cleanedDoc, style, onOpenLink)
                                }
                                Text(
                                    text = annotated,
                                    style = bodyTextStyle(style).copy(
                                        color = if (alertKind != null) style.textPrimary else style.textSecondary,
                                    ),
                                )
                            }
                        } else {
                            RenderBlockNode(
                                node = child,
                                doc = doc,
                                style = style.copy(
                                    textPrimary = if (alertKind != null) style.textPrimary else style.textSecondary,
                                ),
                                config = config,
                                streaming = streaming,
                                onOpenLink = onOpenLink,
                            )
                        }
                    }
                }
            }
        }

        MarkdownElementTypes.UNORDERED_LIST -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                for (child in node.children) {
                    if (child.type == MarkdownElementTypes.LIST_ITEM) {
                        RenderListItem(
                            itemNode = child,
                            doc = doc,
                            style = style,
                            config = config,
                            streaming = streaming,
                            orderedIndex = null,
                            onOpenLink = onOpenLink,
                        )
                    }
                }
            }
        }

        MarkdownElementTypes.ORDERED_LIST -> {
            val startNumber = parseOrderedListStart(node, src)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                var idx = startNumber
                for (child in node.children) {
                    if (child.type == MarkdownElementTypes.LIST_ITEM) {
                        RenderListItem(
                            itemNode = child,
                            doc = doc,
                            style = style,
                            config = config,
                            streaming = streaming,
                            orderedIndex = idx,
                            onOpenLink = onOpenLink,
                        )
                        idx++
                    }
                }
            }
        }

        GFMElementTypes.TABLE -> {
            RenderGfmTable(node = node, doc = doc, style = style, onOpenLink = onOpenLink)
        }

        MarkdownTokenTypes.HORIZONTAL_RULE -> {
            HorizontalDivider(
                color = style.border.copy(alpha = 0.75f),
                thickness = 0.75.dp,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }

        else -> {
            val fallback = src.substring(node.startOffset, node.endOffset).trim()
            if (fallback.isNotEmpty()) {
                Text(text = fallback, style = bodyTextStyle(style))
            }
        }
    }
}

@Composable
private fun RenderListItem(
    itemNode: ASTNode,
    doc: ParsedMarkdownDoc,
    style: RenderStyle,
    config: RenderConfig,
    streaming: Boolean,
    orderedIndex: Int?,
    onOpenLink: ((String) -> Unit)?,
) {
    val src = doc.parseInput
    val checkboxNode = itemNode.children.firstOrNull { it.type == GFMTokenTypes.CHECK_BOX }
    val isChecked = checkboxNode?.let {
        val raw = src.substring(it.startOffset, it.endOffset)
        raw.contains('x', ignoreCase = true)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isChecked != null) {
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(15.dp)
                    .clip(RoundedCornerShape(3.5.dp))
                    .background(if (isChecked) style.accent else Color.Transparent)
                    .border(
                        width = 1.25.dp,
                        color = if (isChecked) style.accent else style.textMuted.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(3.5.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isChecked) {
                    Icon(
                        imageVector = Lucide.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(11.dp),
                    )
                }
            }
        } else {
            Text(
                text = if (orderedIndex != null) "$orderedIndex." else "•",
                style = TextStyle(
                    color = if (orderedIndex != null) style.textSecondary else style.accent.copy(alpha = 0.85f),
                    fontFamily = if (orderedIndex != null) style.monoFontFamily else style.bodyFontFamily,
                    fontSize = if (orderedIndex != null) (style.bodyFontSize.value * 0.86f).sp else style.bodyFontSize,
                    lineHeight = style.bodyLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                modifier = Modifier.widthIn(min = if (orderedIndex != null) 20.dp else 12.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (child in itemNode.children) {
                if (child.type == MarkdownTokenTypes.LIST_BULLET ||
                    child.type == MarkdownTokenTypes.LIST_NUMBER ||
                    child.type == GFMTokenTypes.CHECK_BOX ||
                    child.type == MarkdownTokenTypes.WHITE_SPACE ||
                    child.type == MarkdownTokenTypes.EOL
                ) {
                    continue
                }
                RenderBlockNode(
                    node = child,
                    doc = doc,
                    style = style,
                    config = config,
                    streaming = streaming,
                    onOpenLink = onOpenLink,
                )
            }
        }
    }
}

@Composable
private fun RenderGfmTable(
    node: ASTNode,
    doc: ParsedMarkdownDoc,
    style: RenderStyle,
    onOpenLink: ((String) -> Unit)?,
) {
    val src = doc.parseInput
    val headerNode = node.children.firstOrNull { it.type == GFMElementTypes.HEADER }
    val rowNodes = node.children.filter { it.type == GFMElementTypes.ROW }
    val sepText = node.children
        .firstOrNull { it.type == GFMTokenTypes.TABLE_SEPARATOR }
        ?.let { src.substring(it.startOffset, it.endOffset) }
        .orEmpty()
    val alignments = remember(sepText) { parseTableAlignments(sepText) }

    val headerCells = headerNode?.children?.filter { it.type == GFMTokenTypes.CELL }.orEmpty()
    val bodyRows = rowNodes.map { r -> r.children.filter { it.type == GFMTokenTypes.CELL } }
    val colCount = maxOf(headerCells.size, bodyRows.maxOfOrNull { it.size } ?: 0)
    if (colCount == 0) return

    val colWidths = remember(node.startOffset, node.endOffset, src) {
        IntArray(colCount) { col ->
            var maxLen = headerCells.getOrNull(col)?.let {
                estimateTableCellDisplayChars(src.substring(it.startOffset, it.endOffset), doc.mathExtracted)
            } ?: 4
            for (r in bodyRows) {
                val l = r.getOrNull(col)?.let {
                    estimateTableCellDisplayChars(src.substring(it.startOffset, it.endOffset), doc.mathExtracted)
                } ?: 0
                if (l > maxLen) maxLen = l
            }
            (maxLen * 8 + 30).coerceIn(72, 250)
        }
    }

    val shape = RoundedCornerShape(style.codeRadius)
    val hScroll = rememberScrollState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(style.surface)
            .border(0.75.dp, style.border, shape)
            .horizontalScrollAxisLock()
            .horizontalScroll(hScroll),
    ) {
        Column(modifier = Modifier.width(IntrinsicSize.Max)) {
            if (headerCells.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(style.surfaceElevated),
                ) {
                    for (col in 0 until colCount) {
                        val cell = headerCells.getOrNull(col)
                        val align = alignments.getOrNull(col) ?: PiTableAlign.Default
                        val textAlign = when (align) {
                            PiTableAlign.Center -> TextAlign.Center
                            PiTableAlign.Right -> TextAlign.End
                            PiTableAlign.Left, PiTableAlign.Default -> TextAlign.Start
                        }
                        Box(
                            modifier = Modifier
                                .width(colWidths[col].dp)
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                        ) {
                            if (cell != null) {
                                Text(
                                    text = buildInlineAnnotated(cell, doc, style, onOpenLink).trimEdges(),
                                    style = TextStyle(
                                        color = style.textPrimary,
                                        fontFamily = style.bodyFontFamily,
                                        fontSize = (style.bodyFontSize.value * 0.87f).sp,
                                        lineHeight = (style.bodyLineHeight.value * 0.86f).sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = textAlign,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = style.border, thickness = 0.75.dp)
            }
            bodyRows.forEachIndexed { rIdx, cells ->
                if (rIdx > 0) {
                    HorizontalDivider(color = style.border.copy(alpha = 0.48f), thickness = 0.5.dp)
                }
                val zebraBg = if (rIdx % 2 == 1) {
                    style.surfaceElevated.copy(alpha = if (style.isDark) 0.35f else 0.50f)
                } else {
                    Color.Transparent
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(zebraBg),
                ) {
                    for (col in 0 until colCount) {
                        val cell = cells.getOrNull(col)
                        val align = alignments.getOrNull(col) ?: PiTableAlign.Default
                        val textAlign = when (align) {
                            PiTableAlign.Center -> TextAlign.Center
                            PiTableAlign.Right -> TextAlign.End
                            PiTableAlign.Left, PiTableAlign.Default -> TextAlign.Start
                        }
                        Box(
                            modifier = Modifier
                                .width(colWidths[col].dp)
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                        ) {
                            if (cell != null) {
                                Text(
                                    text = buildInlineAnnotated(cell, doc, style, onOpenLink).trimEdges(),
                                    style = TextStyle(
                                        color = style.textPrimary,
                                        fontFamily = style.bodyFontFamily,
                                        fontSize = (style.bodyFontSize.value * 0.87f).sp,
                                        lineHeight = (style.bodyLineHeight.value * 0.86f).sp,
                                        textAlign = textAlign,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderMarkdownImageChip(
    alt: String,
    url: String,
    style: RenderStyle,
    onOpenLink: ((String) -> Unit)?,
) {
    val shape = RoundedCornerShape(style.codeRadius)
    DisableSelection {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(style.surfaceElevated.copy(alpha = 0.75f))
                .border(0.75.dp, style.border, shape)
                .clickable(enabled = onOpenLink != null && url.isNotBlank()) {
                    onOpenLink?.invoke(url)
                }
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Lucide.Image,
                contentDescription = null,
                tint = style.accent,
                modifier = Modifier.size(15.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = alt.ifBlank { tr("图片附件", "Image") },
                    color = style.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (url.isNotBlank()) {
                    Text(
                        text = url,
                        color = style.textMuted,
                        fontFamily = style.monoFontFamily,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Publication-grade fenced code block with:
 * - Syntax highlighting via [CodeHighlightCache] (JetBrains Mono)
 * - Optional tabular line-number gutter (defaults to `RenderConfig.showLineNumbers`, per-block toggleable)
 * - Soft-wrap vs horizontal-scroll toggle with [horizontalScrollAxisLock]
 * - Auto-collapse for long code blocks (respects `RenderConfig.autoCollapseLongCode`)
 * - Anchor-safe expand/collapse via [LocalRowToggleAnchor]
 * - Auto-resetting Copy button wrapped in [DisableSelection]
 */
@Composable
fun CodexCodeBlock(
    code: String,
    language: String,
    style: RenderStyle = LocalRenderStyle.current,
    streaming: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val config = LocalRenderConfig.current
    val ctx = LocalContext.current
    val toggleAnchor = LocalRowToggleAnchor.current

    val lines = remember(code) { code.lines() }
    val lineCount = lines.size
    val shouldDefaultCollapse = !streaming && config.autoCollapseLongCode && lineCount > 22
    var collapsed by remember(language, shouldDefaultCollapse) { mutableStateOf(shouldDefaultCollapse) }
    var showLineNumbers by remember(config.showLineNumbers) { mutableStateOf(config.showLineNumbers) }
    var wrapLines by remember(config.wrapCodeLines) { mutableStateOf(config.wrapCodeLines) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }

    val displayCode = remember(code, collapsed, lineCount) {
        if (collapsed && lineCount > 14) {
            lines.take(14).joinToString("\n")
        } else {
            code
        }
    }
    val displayLineCount = remember(displayCode, collapsed, lineCount) {
        if (collapsed && lineCount > 14) 14 else lineCount
    }

    val highlighted = remember(displayCode, language, style.syntax, style.isDark) {
        CodeHighlightCache.highlight(displayCode, language, style.syntax, style.isDark)
    }

    val shape = RoundedCornerShape(style.codeRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = language.ifBlank { "text" }.lowercase(),
                    style = TextStyle(
                        color = style.textSecondary,
                        fontFamily = style.monoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$lineCount ${if (lineCount == 1) "L" else "L"}",
                    style = TextStyle(
                        color = style.textMuted,
                        fontFamily = style.monoFontFamily,
                        fontSize = 10.sp,
                        fontFeatureSettings = "tnum",
                    ),
                )
                Spacer(Modifier.weight(1f))
                // Toggle line numbers
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (showLineNumbers) style.accent.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { showLineNumbers = !showLineNumbers }
                        .padding(horizontal = 5.dp, vertical = 3.dp),
                ) {
                    Icon(
                        imageVector = Lucide.Hash,
                        contentDescription = tr("行号", "Line numbers"),
                        tint = if (showLineNumbers) style.accent else style.textMuted,
                        modifier = Modifier.size(12.dp),
                    )
                }
                // Toggle wrap
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (wrapLines) style.accent.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable {
                            toggleAnchor?.invoke()
                            wrapLines = !wrapLines
                        }
                        .padding(horizontal = 5.dp, vertical = 3.dp),
                ) {
                    Icon(
                        imageVector = Lucide.WrapText,
                        contentDescription = tr("自动换行", "Wrap lines"),
                        tint = if (wrapLines) style.accent else style.textMuted,
                        modifier = Modifier.size(12.dp),
                    )
                }
                // Copy button
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("codex-code", code))
                            copied = true
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Lucide.Check else Lucide.Copy,
                        contentDescription = tr("复制代码", "Copy code"),
                        tint = if (copied) style.successColor else style.textMuted,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = if (copied) tr("已复制", "Copied") else tr("复制", "Copy"),
                        style = TextStyle(
                            color = if (copied) style.successColor else style.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
            }
        }
        HorizontalDivider(color = style.border.copy(alpha = 0.72f), thickness = 0.5.dp)

        val codeTextStyle = TextStyle(
            color = style.syntax.plain,
            fontFamily = style.monoFontFamily,
            fontSize = style.codeFontSize,
            lineHeight = style.codeLineHeight,
            lineHeightStyle = CodexLineHeightStyle,
            fontFeatureSettings = "tnum",
        )

        if (wrapLines) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (showLineNumbers) {
                    DisableSelection {
                        val gutterText = remember(displayLineCount) {
                            (1..displayLineCount).joinToString("\n")
                        }
                        Text(
                            text = gutterText,
                            style = codeTextStyle.copy(
                                color = style.textMuted.copy(alpha = 0.65f),
                                textAlign = TextAlign.End,
                            ),
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .widthIn(min = 22.dp),
                        )
                    }
                }
                Text(
                    text = highlighted,
                    style = codeTextStyle,
                    softWrap = true,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            val hScroll = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 9.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (showLineNumbers) {
                    DisableSelection {
                        val gutterText = remember(displayLineCount) {
                            (1..displayLineCount).joinToString("\n")
                        }
                        Text(
                            text = gutterText,
                            style = codeTextStyle.copy(
                                color = style.textMuted.copy(alpha = 0.65f),
                                textAlign = TextAlign.End,
                            ),
                            modifier = Modifier
                                .padding(start = 10.dp, end = 8.dp)
                                .widthIn(min = 22.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScrollAxisLock()
                        .horizontalScroll(hScroll)
                        .padding(start = if (showLineNumbers) 2.dp else 12.dp, end = 12.dp),
                ) {
                    Text(
                        text = highlighted,
                        style = codeTextStyle,
                        softWrap = false,
                    )
                }
            }
        }

        if (!streaming && lineCount > 22) {
            DisableSelection {
                HorizontalDivider(color = style.border.copy(alpha = 0.55f), thickness = 0.5.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            toggleAnchor?.invoke()
                            collapsed = !collapsed
                        }
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (collapsed) Lucide.ChevronDown else Lucide.ChevronUp,
                        contentDescription = null,
                        tint = style.accent,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (collapsed) {
                            tr("展开全部 $lineCount 行", "Show all $lineCount lines")
                        } else {
                            tr("收起代码", "Collapse code")
                        },
                        style = TextStyle(
                            color = style.accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
            }
        }
    }
}

private fun buildInlineAnnotated(
    node: ASTNode,
    doc: ParsedMarkdownDoc,
    style: RenderStyle,
    onOpenLink: ((String) -> Unit)?,
): AnnotatedString = buildAnnotatedString {
    appendInlineNode(node, doc, style, onOpenLink)
}

private fun AnnotatedString.Builder.appendInlineNode(
    node: ASTNode,
    doc: ParsedMarkdownDoc,
    style: RenderStyle,
    onOpenLink: ((String) -> Unit)?,
) {
    val src = doc.parseInput
    when (node.type) {
        MarkdownElementTypes.STRONG -> {
            val start = length
            for (child in node.children) {
                if (child.type != MarkdownTokenTypes.EMPH) {
                    appendInlineNode(child, doc, style, onOpenLink)
                }
            }
            addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
        }

        MarkdownElementTypes.EMPH -> {
            val start = length
            for (child in node.children) {
                if (child.type != MarkdownTokenTypes.EMPH) {
                    appendInlineNode(child, doc, style, onOpenLink)
                }
            }
            addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
        }

        GFMElementTypes.STRIKETHROUGH -> {
            val start = length
            for (child in node.children) {
                if (child.type != GFMTokenTypes.TILDE) {
                    appendInlineNode(child, doc, style, onOpenLink)
                }
            }
            addStyle(
                SpanStyle(textDecoration = TextDecoration.LineThrough, color = style.textMuted),
                start,
                length,
            )
        }

        MarkdownElementTypes.CODE_SPAN -> {
            val raw = src.substring(node.startOffset, node.endOffset)
            val inner = raw.trim('`').trim()
            val start = length
            append(" $inner ")
            addStyle(
                SpanStyle(
                    fontFamily = style.monoFontFamily,
                    fontSize = (style.bodyFontSize.value * 0.87f).sp,
                    color = style.textPrimary,
                    background = style.surfaceElevated,
                ),
                start,
                length,
            )
        }

        MarkdownElementTypes.INLINE_LINK -> {
            val labelNode = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
            val destNode = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
            val url = destNode?.let { src.substring(it.startOffset, it.endOffset).trim('<', '>', ' ') }.orEmpty()
            val start = length
            if (labelNode != null) {
                for (child in labelNode.children) {
                    if (child.type != MarkdownTokenTypes.LBRACKET && child.type != MarkdownTokenTypes.RBRACKET) {
                        appendInlineNode(child, doc, style, onOpenLink)
                    }
                }
            } else {
                append(url)
            }
            val end = length
            if (end > start && url.isNotBlank()) {
                val linkStyle = TextLinkStyles(
                    style = SpanStyle(
                        color = style.link,
                        textDecoration = TextDecoration.Underline,
                    ),
                )
                if (onOpenLink != null) {
                    addLink(
                        LinkAnnotation.Clickable(
                            tag = "codex_link",
                            styles = linkStyle,
                            linkInteractionListener = { onOpenLink(url) },
                        ),
                        start = start,
                        end = end,
                    )
                } else {
                    addLink(
                        LinkAnnotation.Url(url = url, styles = linkStyle),
                        start = start,
                        end = end,
                    )
                }
            }
        }

        MarkdownElementTypes.IMAGE -> {
            val linkNode = node.children.firstOrNull { it.type == MarkdownElementTypes.INLINE_LINK }
            val alt = linkNode?.children
                ?.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
                ?.let { src.substring(it.startOffset, it.endOffset).trim('[', ']') }
                .orEmpty()
                .ifBlank { tr("图片", "Image") }
            val url = linkNode?.children
                ?.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
                ?.let { src.substring(it.startOffset, it.endOffset).trim('<', '>', ' ') }
                .orEmpty()
            val start = length
            append("[$alt]")
            val end = length
            if (url.isNotBlank() && onOpenLink != null) {
                addLink(
                    LinkAnnotation.Clickable(
                        tag = "codex_img",
                        styles = TextLinkStyles(SpanStyle(color = style.link)),
                        linkInteractionListener = { onOpenLink(url) },
                    ),
                    start = start,
                    end = end,
                )
            }
        }

        GFMTokenTypes.GFM_AUTOLINK, MarkdownTokenTypes.AUTOLINK -> {
            val url = src.substring(node.startOffset, node.endOffset).trim('<', '>')
            val start = length
            append(url)
            val end = length
            val linkStyle = TextLinkStyles(
                style = SpanStyle(color = style.link, textDecoration = TextDecoration.Underline),
            )
            if (onOpenLink != null) {
                addLink(
                    LinkAnnotation.Clickable(
                        tag = "codex_autolink",
                        styles = linkStyle,
                        linkInteractionListener = { onOpenLink(url) },
                    ),
                    start = start,
                    end = end,
                )
            } else {
                addLink(LinkAnnotation.Url(url = url, styles = linkStyle), start = start, end = end)
            }
        }

        MarkdownTokenTypes.HARD_LINE_BREAK -> append('\n')
        MarkdownTokenTypes.EOL -> append(' ')

        else -> {
            if (node.children.isEmpty()) {
                val raw = src.substring(node.startOffset, node.endOffset)
                appendTextWithInlineMath(raw, doc.mathExtracted, style)
            } else {
                for (child in node.children) {
                    appendInlineNode(child, doc, style, onOpenLink)
                }
            }
        }
    }
}

private fun AnnotatedString.Builder.appendTextWithInlineMath(
    raw: String,
    mathExtracted: InlineMath.Extracted?,
    style: RenderStyle,
) {
    if (mathExtracted == null || !mathExtracted.hasInlineMath || !raw.contains(mathExtracted.markerPrefix)) {
        append(raw)
        return
    }
    val segments = InlineMath.splitSegments(
        text = raw,
        markerPrefix = mathExtracted.markerPrefix,
        markerSuffix = mathExtracted.markerSuffix,
    )
    for (seg in segments) {
        when (seg) {
            is InlineMath.Segment.Text -> append(seg.text)
            is InlineMath.Segment.MathRef -> {
                val entry = mathExtracted.entries.getOrNull(seg.index)
                if (entry != null) {
                    val pretty = entry.unicodeFallback.ifBlank { Latex.toUnicode(entry.tex) ?: entry.tex }
                    val start = length
                    append(pretty)
                    addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Serif,
                            fontStyle = FontStyle.Italic,
                            color = style.textPrimary,
                            background = style.accent.copy(alpha = if (style.isDark) 0.11f else 0.08f),
                        ),
                        start,
                        length,
                    )
                }
            }
        }
    }
}

private fun extractStandaloneImage(paragraphNode: ASTNode, src: String): Pair<String, String>? {
    val meaningful = paragraphNode.children.filter {
        it.type != MarkdownTokenTypes.WHITE_SPACE && it.type != MarkdownTokenTypes.EOL
    }
    if (meaningful.size != 1 || meaningful[0].type != MarkdownElementTypes.IMAGE) return null
    val linkNode = meaningful[0].children.firstOrNull { it.type == MarkdownElementTypes.INLINE_LINK } ?: return null
    val alt = linkNode.children
        .firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
        ?.let { src.substring(it.startOffset, it.endOffset).trim('[', ']') }
        .orEmpty()
    val url = linkNode.children
        .firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
        ?.let { src.substring(it.startOffset, it.endOffset).trim('<', '>', ' ') }
        .orEmpty()
    return alt to url
}

private fun extractFenceBody(fenceNode: ASTNode, src: String): String {
    val sb = StringBuilder()
    var seenContent = false
    for (child in fenceNode.children) {
        when (child.type) {
            MarkdownTokenTypes.CODE_FENCE_CONTENT -> {
                sb.append(src, child.startOffset, child.endOffset)
                seenContent = true
            }
            MarkdownTokenTypes.EOL -> {
                if (seenContent) sb.append('\n')
            }
        }
    }
    return sb.toString().trimEnd('\n')
}

private fun parseOrderedListStart(listNode: ASTNode, src: String): Int {
    val firstItem = listNode.children.firstOrNull { it.type == MarkdownElementTypes.LIST_ITEM } ?: return 1
    val numToken = firstItem.children.firstOrNull { it.type == MarkdownTokenTypes.LIST_NUMBER } ?: return 1
    val digits = src.substring(numToken.startOffset, numToken.endOffset).takeWhile { it.isDigit() }
    return digits.toIntOrNull()?.coerceAtLeast(0) ?: 1
}

private fun AnnotatedString.trimLeadingSpace(): AnnotatedString {
    val idx = text.indexOfFirst { !it.isWhitespace() }
    return if (idx <= 0) this else subSequence(idx, length)
}

private fun AnnotatedString.trimEdges(): AnnotatedString {
    val start = text.indexOfFirst { !it.isWhitespace() }
    if (start < 0) return AnnotatedString("")
    val end = text.indexOfLast { !it.isWhitespace() } + 1
    return if (start == 0 && end == length) this else subSequence(start, end)
}

private enum class GfmAlertKind {
    Note, Tip, Important, Warning, Caution;

    fun label(): String = when (this) {
        Note -> tr("说明 · NOTE", "NOTE")
        Tip -> tr("提示 · TIP", "TIP")
        Important -> tr("重要 · IMPORTANT", "IMPORTANT")
        Warning -> tr("警告 · WARNING", "WARNING")
        Caution -> tr("注意 · CAUTION", "CAUTION")
    }

    fun color(style: RenderStyle): Color = when (this) {
        Note -> style.infoColor
        Tip -> style.successColor
        Important -> style.notePurple
        Warning -> style.warningColor
        Caution -> style.dangerColor
    }
}

private val GFM_ALERT_HEADER_REGEX = Regex("""^\s*\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)](?:[ \t]+|\r?\n|$)""", RegexOption.IGNORE_CASE)

private fun detectGfmAlert(rawQuote: String): GfmAlertKind? {
    val first = rawQuote.lineSequence().firstOrNull()?.trimStart('>', ' ', '\t') ?: return null
    return when {
        first.startsWith("[!NOTE]", ignoreCase = true) -> GfmAlertKind.Note
        first.startsWith("[!TIP]", ignoreCase = true) -> GfmAlertKind.Tip
        first.startsWith("[!IMPORTANT]", ignoreCase = true) -> GfmAlertKind.Important
        first.startsWith("[!WARNING]", ignoreCase = true) -> GfmAlertKind.Warning
        first.startsWith("[!CAUTION]", ignoreCase = true) -> GfmAlertKind.Caution
        else -> null
    }
}

internal fun stripLeadingGfmAlertMarker(paragraph: String): String =
    paragraph.replaceFirst(GFM_ALERT_HEADER_REGEX, "").trimStart()
