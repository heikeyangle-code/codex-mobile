package app.codex.core.render

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import org.intellij.markdown.IElementType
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

    fun get(source: String): ParsedMarkdownDoc? = synchronized(lock) { cache[source] }

    fun parse(source: String): ParsedMarkdownDoc {
        val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(source)
        return ParsedMarkdownDoc(source = source, root = tree)
    }

    fun getOrParseSettled(source: String): ParsedMarkdownDoc {
        synchronized(lock) { cache[source]?.let { return it } }
        val parsed = parse(source)
        synchronized(lock) { cache[source] = parsed }
        return parsed
    }

    fun clear() {
        synchronized(lock) { cache.clear() }
    }
}

data class ParsedMarkdownDoc(
    val source: String,
    val root: ASTNode,
)

private const val SYNC_SETTLED_CHAR_LIMIT = 2048
private const val SYNC_STREAMING_CHAR_LIMIT = 800

/**
 * Dual-path zero-flash GFM Markdown composable driven exclusively by [LocalRenderStyle].
 *
 * - Settled short/cached messages parse synchronously on frame 0 (no 0-height collapse).
 * - Long or streaming replies parse off-main via a conflated channel while keeping
 *   `retainedDoc` on screen across sync->async transitions (zero raw-markdown flash).
 * - Never throttles streaming input (preserves [TailFollow] bottom-anchor stability).
 * - Never uses `BoxWithConstraints` or `SubcomposeLayout`.
 */
@Composable
fun CodexMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    style: RenderStyle = LocalRenderStyle.current,
) {
    val cached = remember(markdown) { MarkdownDocCache.get(markdown) }
    val canSyncParse = cached != null ||
        (!streaming && markdown.length <= SYNC_SETTLED_CHAR_LIMIT) ||
        (streaming && markdown.length <= SYNC_STREAMING_CHAR_LIMIT)

    var retainedDoc by remember {
        mutableStateOf(
            cached ?: if (canSyncParse) {
                if (streaming) MarkdownDocCache.parse(markdown) else MarkdownDocCache.getOrParseSettled(markdown)
            } else {
                null
            },
        )
    }

    if (canSyncParse) {
        val immediate = cached ?: remember(markdown, streaming) {
            if (streaming) MarkdownDocCache.parse(markdown) else MarkdownDocCache.getOrParseSettled(markdown)
        }
        retainedDoc = immediate
    } else {
        val channel = remember { Channel<Pair<String, Boolean>>(Channel.CONFLATED) }
        channel.trySend(markdown to streaming)
        LaunchedEffect(channel) {
            for ((src, isStreaming) in channel) {
                val parsed = withContext(Dispatchers.Default) {
                    if (isStreaming) MarkdownDocCache.parse(src) else MarkdownDocCache.getOrParseSettled(src)
                }
                retainedDoc = parsed
            }
        }
    }

    val doc = retainedDoc
    if (doc == null) {
        Text(
            text = if (streaming) "$markdown ▍" else markdown,
            color = style.textPrimary,
            style = TextStyle(
                fontFamily = style.bodyFontFamily,
                fontSize = style.bodyFontSize,
                lineHeight = style.bodyLineHeight,
            ),
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val children = doc.root.children.filterNot { it.type == MarkdownTokenTypes.EOL }
        children.forEachIndexed { idx, child ->
            val isLast = streaming && idx == children.lastIndex
            RenderBlockNode(
                node = child,
                source = doc.source,
                style = style,
                appendCursor = isLast,
            )
        }
    }
}

@Composable
private fun RenderBlockNode(
    node: ASTNode,
    source: String,
    style: RenderStyle,
    appendCursor: Boolean,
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
                1 -> 21.sp
                2 -> 18.sp
                3 -> 16.sp
                else -> 15.sp
            }
            val contentNode = node.children.firstOrNull { it.type == MarkdownTokenTypes.ATX_CONTENT } ?: node
            val text = buildInlineAnnotated(contentNode, source, style, appendCursor)
            Text(
                text = text,
                color = style.textPrimary,
                style = TextStyle(
                    fontFamily = style.bodyFontFamily,
                    fontSize = size,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = (size.value + 7f).sp,
                ),
            )
        }

        MarkdownElementTypes.PARAGRAPH -> {
            val text = buildInlineAnnotated(node, source, style, appendCursor)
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
            val code = extractCodeFenceBody(node, source)
            CodexCodeBlock(code = code, language = lang, style = style)
        }

        MarkdownElementTypes.CODE_BLOCK -> {
            val code = source.substring(node.startOffset, node.endOffset).trimEnd()
            CodexCodeBlock(code = code, language = "", style = style)
        }

        MarkdownElementTypes.BLOCK_QUOTE -> {
            Row(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(20.dp)
                        .background(style.blockquoteBar, RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.width(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    node.children
                        .filterNot { it.type == MarkdownTokenTypes.BLOCK_QUOTE || it.type == MarkdownTokenTypes.EOL }
                        .forEach { child ->
                            RenderBlockNode(child, source, style, appendCursor = false)
                        }
                }
            }
        }

        MarkdownElementTypes.UNORDERED_LIST,
        MarkdownElementTypes.ORDERED_LIST,
        -> {
            val ordered = node.type == MarkdownElementTypes.ORDERED_LIST
            var index = 1
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                node.children.filter { it.type == MarkdownElementTypes.LIST_ITEM }.forEach { item ->
                    val bullet = if (ordered) "${index++}." else "•"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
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
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            item.children
                                .filterNot {
                                    it.type == MarkdownTokenTypes.LIST_BULLET ||
                                        it.type == MarkdownTokenTypes.LIST_NUMBER ||
                                        it.type == MarkdownTokenTypes.EOL
                                }
                                .forEach { child ->
                                    RenderBlockNode(child, source, style, appendCursor = false)
                                }
                        }
                    }
                }
            }
        }

        MarkdownTokenTypes.HORIZONTAL_RULE -> {
            HorizontalDivider(color = style.border, thickness = 1.dp)
        }

        else -> {
            val raw = source.substring(node.startOffset, node.endOffset).trim()
            if (raw.isNotEmpty()) {
                Text(
                    text = if (appendCursor) "$raw ▍" else raw,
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

@Suppress("DEPRECATION")
@Composable
fun CodexCodeBlock(
    code: String,
    language: String,
    style: RenderStyle = LocalRenderStyle.current,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }
    val highlighted = remember(code, language, style.isDark, style.syntax) {
        CodeHighlightCache.highlight(code, language, style.syntax, style.isDark)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.codeRadius))
            .background(style.surfaceCode)
            .border(1.dp, style.border, RoundedCornerShape(style.codeRadius)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(style.surfaceElevated)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = language.ifBlank { tr("代码", "Code") },
                color = style.textSecondary,
                style = TextStyle(
                    fontFamily = style.monoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                },
            ) {
                Text(
                    text = if (copied) tr("已复制", "Copied") else tr("复制", "Copy"),
                    color = style.accent,
                    fontSize = 12.sp,
                )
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
    style: RenderStyle,
    appendCursor: Boolean,
): AnnotatedString = buildAnnotatedString {
    appendInlineNode(node, source, style)
    if (appendCursor) {
        pushStyle(SpanStyle(color = style.accent))
        append(" ▍")
        pop()
    }
}

private fun AnnotatedString.Builder.appendInlineNode(
    node: ASTNode,
    source: String,
    style: RenderStyle,
) {
    when (node.type) {
        MarkdownElementTypes.STRONG -> {
            pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
            node.children
                .filterNot { it.type == MarkdownTokenTypes.EMPH }
                .forEach { appendInlineNode(it, source, style) }
            pop()
        }
        MarkdownElementTypes.EMPH -> {
            pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
            node.children
                .filterNot { it.type == MarkdownTokenTypes.EMPH }
                .forEach { appendInlineNode(it, source, style) }
            pop()
        }
        GFMElementTypes.STRIKETHROUGH -> {
            pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = style.textMuted))
            node.children
                .filterNot { it.type == GFMTokenTypes.TILDE }
                .forEach { appendInlineNode(it, source, style) }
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
            append(raw)
            pop()
        }
        MarkdownElementTypes.INLINE_LINK -> {
            val labelNode = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
            val text = labelNode?.let { source.substring(it.startOffset, it.endOffset).trim('[', ']') }
                ?: source.substring(node.startOffset, node.endOffset)
            pushStyle(SpanStyle(color = style.link, textDecoration = TextDecoration.Underline))
            append(text)
            pop()
        }
        else -> {
            if (node.children.isEmpty()) {
                val slice = source.substring(node.startOffset, node.endOffset)
                append(slice)
            } else {
                node.children.forEach { appendInlineNode(it, source, style) }
            }
        }
    }
}
