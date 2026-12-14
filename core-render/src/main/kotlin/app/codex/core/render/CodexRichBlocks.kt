package app.codex.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.rich.CsvFormat
import app.codex.core.render.rich.CsvParseResult
import app.codex.core.render.rich.CsvTable
import app.codex.core.render.rich.FenceInfo
import app.codex.core.render.rich.JsonArrayNode
import app.codex.core.render.rich.JsonObjectNode
import app.codex.core.render.rich.JsonScalarKind
import app.codex.core.render.rich.JsonScalarNode
import app.codex.core.render.rich.JsonTree
import app.codex.core.render.rich.JsonTreeNode
import app.codex.core.render.rich.JsonTreeResult
import app.codex.core.render.rich.svg.MathSvg
import app.codex.core.render.rich.svg.MermaidSvg
import app.codex.core.render.rich.svg.PiSvgTheme
import app.codex.core.render.rich.svg.RenderMermaidOutput
import app.codex.core.render.rich.svg.RenderSvgResult
import com.caverock.androidsvg.SVG
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Table
import com.composables.icons.lucide.Workflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun RenderStyle.toSvgTheme(): PiSvgTheme = PiSvgTheme(
    background = surfaceCode.toHexRgb(),
    foreground = textPrimary.toHexRgb(),
    accent = accent.toHexRgb(),
    muted = textMuted.toHexRgb(),
)

private fun Color.toHexRgb(): String = String.format("#%06X", 0xFFFFFF and this.toArgb())

private fun rasterizeSvgString(svg: String, targetWidthPx: Int, density: Float): Bitmap? = runCatching {
    val parsed = SVG.getFromString(svg)
    val docW = parsed.documentWidth.takeIf { it > 0f } ?: parsed.documentViewBox?.width() ?: targetWidthPx.toFloat()
    val docH = parsed.documentHeight.takeIf { it > 0f } ?: parsed.documentViewBox?.height() ?: (targetWidthPx * 0.4f)
    val aspect = (docH / docW).coerceIn(0.08f, 3.0f)
    val maxW = targetWidthPx.coerceIn(120, 1440)
    val renderW = (docW * density).toInt().coerceIn(80, maxW)
    val renderH = (renderW * aspect).toInt().coerceIn(32, 1600)
    parsed.setDocumentWidth(renderW.toFloat())
    parsed.setDocumentHeight(renderH.toFloat())
    val bmp = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    parsed.renderToCanvas(canvas)
    bmp
}.getOrNull()

/**
 * Rich fenced block dispatcher for settled Markdown code fences:
 * - `mermaid` -> Chromium Skia high-DPI diagram (with Source toggle)
 * - `csv` / `tsv` -> Scrollable RFC 4180 data table (with Source toggle)
 * - `json` / `jsonc` -> Collapsible interactive JSON tree (with Source toggle)
 * - Everything else (or while streaming) -> Sleek Codex Desktop [CodexCodeBlock]
 *
 * Strictly zero `BoxWithConstraints` / `SubcomposeLayout` (uses `LocalConfiguration.current.screenWidthDp`).
 */
@Composable
internal fun CodexRichFenceBlock(
    code: String,
    rawInfo: String,
    settled: Boolean,
    style: RenderStyle,
) {
    val fence = remember(rawInfo) { FenceInfo.parse(rawInfo) }
    val lang = fence.language.lowercase()
    val config = LocalRenderConfig.current

    if (settled && config.enableRichWebView && lang == "mermaid" && code.isNotBlank()) {
        CodexMermaidBlock(source = code, style = style)
        return
    }
    if (settled && (lang == "csv" || lang == "tsv") && code.isNotBlank()) {
        val format = if (lang == "tsv") CsvFormat.Tsv else CsvFormat.Csv
        val parsed = remember(code, format) { CsvTable.parse(code, format) }
        if (parsed is CsvParseResult.Table && parsed.rows.isNotEmpty()) {
            CodexCsvRichBlock(table = parsed, raw = code, language = lang, style = style)
            return
        }
    }
    if (settled && (lang == "json" || lang == "jsonc") && code.isNotBlank() && code.length <= 64 * 1024) {
        val parsed = remember(code) { JsonTree.parse(code) }
        if (parsed is JsonTreeResult.Tree && parsed.nodeCount in 2..2000) {
            CodexJsonRichBlock(root = parsed.root, raw = code, label = fence.title ?: lang, style = style)
            return
        }
    }
    CodexCodeBlock(
        code = code,
        language = fence.title?.takeIf { it.isNotBlank() } ?: fence.language,
        style = style,
        streaming = !settled,
    )
}

@Suppress("DEPRECATION")
@Composable
private fun CodexMermaidBlock(
    source: String,
    style: RenderStyle,
) {
    val clipboard = LocalClipboardManager.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val density = LocalDensity.current.density
    val targetWidthPx = remember(screenWidthDp, density) {
        ((screenWidthDp - 48).coerceAtLeast(240) * density).toInt()
    }
    val svgTheme = remember(style) { style.toSvgTheme() }
    var showSource by remember(source) { mutableStateOf(false) }
    var copied by remember(source) { mutableStateOf(false) }
    var bitmap by remember(source, svgTheme) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(source, svgTheme) { mutableStateOf(false) }

    LaunchedEffect(source, targetWidthPx, svgTheme) {
        failed = false
        val result = MermaidSvg.renderMermaidDiagram(source = source, widthPx = targetWidthPx, theme = svgTheme)
        when (result) {
            is RenderMermaidOutput.Raster -> bitmap = result.bitmap
            is RenderMermaidOutput.Vector -> {
                val bmp = withContext(Dispatchers.Default) {
                    rasterizeSvgString(result.svg.svg, targetWidthPx, density)
                }
                if (bmp != null) bitmap = bmp else failed = true
            }
            is RenderMermaidOutput.Failure -> failed = true
        }
    }

    Column(
        modifier = Modifier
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
                Icon(Lucide.Workflow, contentDescription = null, tint = style.accent, modifier = Modifier.size(13.dp))
                Text(
                    text = "mermaid",
                    color = style.textSecondary,
                    style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!failed) {
                    CompactHeaderChip(
                        label = if (showSource) tr("图表", "Diagram") else tr("源码", "Source"),
                        style = style,
                        onClick = { showSource = !showSource },
                    )
                }
                CompactCopyAction(copied = copied, style = style) {
                    clipboard.setText(AnnotatedString(source))
                    copied = true
                }
            }
        }
        val bmp = bitmap
        if (!showSource && !failed && bmp != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Mermaid diagram",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.heightIn(min = 80.dp, max = 420.dp),
                )
            }
        } else {
            val highlighted = remember(source, style.isDark, style.syntax) {
                CodeHighlightCache.highlight(source, "mermaid", style.syntax, style.isDark)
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
}

/**
 * Display math block (`$$ ... $$`): renders crisp offline MathJax 4 SVG when enabled,
 * falling back cleanly to `Latex.toUnicode` so there is never an empty box.
 */
@Composable
internal fun CodexDisplayMathBlock(
    tex: String,
    style: RenderStyle,
) {
    val config = LocalRenderConfig.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val density = LocalDensity.current.density
    val targetWidthPx = remember(screenWidthDp, density) {
        ((screenWidthDp - 48).coerceAtLeast(220) * density).toInt()
    }
    val svgTheme = remember(style) { style.toSvgTheme() }
    val unicodeFallback = remember(tex) { Latex.toUnicode(tex)?.ifBlank { tex } ?: tex }
    var bitmap by remember(tex, svgTheme) { mutableStateOf<Bitmap?>(null) }

    if (config.enableRichWebView) {
        LaunchedEffect(tex, targetWidthPx, svgTheme) {
            val res = MathSvg.renderMathSvg(source = tex, display = true, widthPx = targetWidthPx, theme = svgTheme)
            if (res is RenderSvgResult.Ok) {
                bitmap = withContext(Dispatchers.Default) {
                    rasterizeSvgString(res.svg, targetWidthPx, density)
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.codeRadius))
            .background(style.surfaceCode.copy(alpha = 0.72f))
            .border(0.75.dp, style.border, RoundedCornerShape(style.codeRadius))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = unicodeFallback,
                contentScale = ContentScale.Fit,
                modifier = Modifier.heightIn(min = 24.dp, max = 180.dp),
            )
        } else {
            Text(
                text = unicodeFallback,
                color = style.textPrimary,
                style = TextStyle(
                    fontFamily = style.monoFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                ),
            )
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun CodexCsvRichBlock(
    table: CsvParseResult.Table,
    raw: String,
    language: String,
    style: RenderStyle,
) {
    val clipboard = LocalClipboardManager.current
    var showSource by remember(raw) { mutableStateOf(false) }
    var copied by remember(raw) { mutableStateOf(false) }

    Column(
        modifier = Modifier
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
                Icon(Lucide.Table, contentDescription = null, tint = style.accent, modifier = Modifier.size(13.dp))
                Text(
                    text = "$language · ${table.rows.size}×${table.columnCount}",
                    color = style.textSecondary,
                    style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 11.sp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactHeaderChip(
                    label = if (showSource) tr("表格", "Table") else tr("源码", "Source"),
                    style = style,
                    onClick = { showSource = !showSource },
                )
                CompactCopyAction(copied = copied, style = style) {
                    clipboard.setText(AnnotatedString(raw))
                    copied = true
                }
            }
        }
        if (showSource) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = raw,
                    color = style.syntax.plain,
                    style = TextStyle(fontFamily = style.monoFontFamily, fontSize = style.codeFontSize, lineHeight = style.codeLineHeight),
                )
            }
        } else {
            val previewRows = remember(table) { table.rows.take(50) }
            val allRows = remember(table, previewRows) {
                buildList {
                    if (table.header.isNotEmpty()) add(table.header)
                    addAll(previewRows)
                }
            }
            val availDp = (LocalConfiguration.current.screenWidthDp - 40).coerceAtLeast(240).toFloat()
            val colWidths = remember(allRows, availDp) {
                val maxChars = MutableList(table.columnCount) { 2 }
                for (r in allRows) {
                    r.forEachIndexed { idx, cell ->
                        if (idx < maxChars.size) {
                            maxChars[idx] = maxOf(maxChars[idx], estimateTableCellDisplayChars(cell))
                        }
                    }
                }
                computePiTableColumnWidthsDp(maxChars, availableDp = availDp)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                allRows.forEachIndexed { rIdx, row ->
                    val isHeader = rIdx == 0 && table.header.isNotEmpty()
                    Row(
                        modifier = Modifier
                            .background(if (isHeader) style.surfaceElevated.copy(alpha = 0.65f) else Color.Transparent)
                            .padding(vertical = 6.dp),
                    ) {
                        colWidths.forEachIndexed { cIdx, widthDp ->
                            Text(
                                text = row.getOrNull(cIdx).orEmpty(),
                                color = if (isHeader) style.textPrimary else style.textSecondary,
                                style = TextStyle(
                                    fontFamily = style.monoFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .width(widthDp.dp)
                                    .padding(horizontal = 10.dp),
                            )
                        }
                    }
                    if (rIdx < allRows.lastIndex) {
                        HorizontalDivider(color = style.border.copy(alpha = 0.55f), thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun CodexJsonRichBlock(
    root: JsonTreeNode,
    raw: String,
    label: String,
    style: RenderStyle,
) {
    val clipboard = LocalClipboardManager.current
    var treeMode by remember(raw) { mutableStateOf(false) }
    var copied by remember(raw) { mutableStateOf(false) }
    val expandedPaths = remember(raw) { mutableStateMapOf("$" to true) }

    Column(
        modifier = Modifier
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
                Icon(Lucide.FileCode2, contentDescription = null, tint = style.textSecondary, modifier = Modifier.size(13.dp))
                Text(
                    text = label,
                    color = style.textSecondary,
                    style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactHeaderChip(
                    label = if (treeMode) tr("源码", "Code") else tr("树视图", "Tree"),
                    style = style,
                    onClick = { treeMode = !treeMode },
                )
                CompactCopyAction(copied = copied, style = style) {
                    clipboard.setText(AnnotatedString(raw))
                    copied = true
                }
            }
        }
        if (treeMode) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                JsonTreeNodeRow(
                    keyLabel = null,
                    node = root,
                    depth = 0,
                    expandedPaths = expandedPaths,
                    style = style,
                )
            }
        } else {
            val highlighted = remember(raw, style.isDark, style.syntax) {
                CodeHighlightCache.highlight(raw, "json", style.syntax, style.isDark)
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
}

@Composable
private fun JsonTreeNodeRow(
    keyLabel: String?,
    node: JsonTreeNode,
    depth: Int,
    expandedPaths: MutableMap<String, Boolean>,
    style: RenderStyle,
) {
    val indent = (depth * 14).dp
    when (node) {
        is JsonObjectNode -> {
            val expanded = expandedPaths[node.path] ?: (depth < 1)
            Row(
                modifier = Modifier
                    .padding(start = indent)
                    .clickable { expandedPaths[node.path] = !expanded }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = style.textMuted,
                    modifier = Modifier.size(12.dp),
                )
                if (keyLabel != null) {
                    Text(
                        text = "\"$keyLabel\": ",
                        color = style.syntax.property,
                        style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 12.sp),
                    )
                }
                Text(
                    text = if (expanded) "{" else "{ ${node.entries.size} }",
                    color = style.syntax.punctuation,
                    style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 12.sp),
                )
            }
            if (expanded) {
                node.entries.take(60).forEach { entry ->
                    JsonTreeNodeRow(entry.key, entry.value, depth + 1, expandedPaths, style)
                }
            }
        }

        is JsonArrayNode -> {
            val expanded = expandedPaths[node.path] ?: (depth < 1)
            Row(
                modifier = Modifier
                    .padding(start = indent)
                    .clickable { expandedPaths[node.path] = !expanded }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = style.textMuted,
                    modifier = Modifier.size(12.dp),
                )
                if (keyLabel != null) {
                    Text(
                        text = "\"$keyLabel\": ",
                        color = style.syntax.property,
                        style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 12.sp),
                    )
                }
                Text(
                    text = if (expanded) "[" else "[ ${node.items.size} ]",
                    color = style.syntax.punctuation,
                    style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 12.sp),
                )
            }
            if (expanded) {
                node.items.take(60).forEach { item ->
                    JsonTreeNodeRow("[${item.index}]", item.value, depth + 1, expandedPaths, style)
                }
            }
        }

        is JsonScalarNode -> {
            val valueColor = when (node.kind) {
                JsonScalarKind.String -> style.syntax.string
                JsonScalarKind.Number -> style.syntax.number
                JsonScalarKind.Boolean -> style.syntax.keyword
                JsonScalarKind.Null -> style.textMuted
            }
            Row(
                modifier = Modifier.padding(start = indent + 16.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (keyLabel != null) {
                    Text(
                        text = "$keyLabel: ",
                        color = style.syntax.property,
                        style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 12.sp),
                    )
                }
                Text(
                    text = node.literal,
                    color = valueColor,
                    style = TextStyle(fontFamily = style.monoFontFamily, fontSize = 12.sp),
                )
            }
        }
    }
}

@Composable
internal fun CompactHeaderChip(
    label: String,
    style: RenderStyle,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(style.surfaceCode.copy(alpha = 0.7f))
            .border(0.5.dp, style.border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 2.5.dp),
    ) {
        Text(
            text = label,
            color = style.textSecondary,
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
internal fun CompactCopyAction(
    copied: Boolean,
    style: RenderStyle,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = if (copied) Lucide.Check else Lucide.Copy,
            contentDescription = null,
            tint = if (copied) style.accent else style.textSecondary,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = if (copied) tr("已复制", "Copied") else tr("复制", "Copy"),
            color = if (copied) style.accent else style.textSecondary,
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
        )
    }
}
