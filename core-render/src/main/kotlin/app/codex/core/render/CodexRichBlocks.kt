package app.codex.core.render

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.rich.CsvFormat
import app.codex.core.render.rich.CsvParseResult
import app.codex.core.render.rich.CsvTable
import app.codex.core.render.rich.FenceInfo
import app.codex.core.render.rich.FenceSniff
import app.codex.core.render.rich.JsonArrayNode
import app.codex.core.render.rich.JsonObjectNode
import app.codex.core.render.rich.JsonScalarKind
import app.codex.core.render.rich.JsonScalarNode
import app.codex.core.render.rich.JsonTree
import app.codex.core.render.rich.JsonTreeNode
import app.codex.core.render.rich.JsonTreeResult
import app.codex.core.render.rich.ParsedStackTrace
import app.codex.core.render.rich.StackTrace
import app.codex.core.render.rich.StackTraceResult
import app.codex.core.render.rich.XmlNode
import app.codex.core.render.rich.XmlTreeParser
import app.codex.core.render.rich.XmlTreeResult
import app.codex.core.render.rich.YamlListNode
import app.codex.core.render.rich.YamlMapNode
import app.codex.core.render.rich.YamlScalarKind
import app.codex.core.render.rich.YamlScalarNode
import app.codex.core.render.rich.YamlTree
import app.codex.core.render.rich.YamlTreeNode
import app.codex.core.render.rich.YamlTreeResult
import app.codex.core.render.rich.rememberTreeParse
import app.codex.core.render.rich.svg.MathSvg
import app.codex.core.render.rich.svg.MermaidSvg
import app.codex.core.render.rich.svg.PiSvgTheme
import app.codex.core.render.rich.svg.RenderMermaidOutput
import app.codex.core.render.rich.svg.RenderSvgResult
import app.codex.core.render.rich.svg.SvgSanitizeResult
import app.codex.core.render.rich.svg.SvgSanitizer
import com.caverock.androidsvg.SVG
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Expand
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Table
import com.composables.icons.lucide.Workflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Pure-JVM rich fence classification result so routing logic is 100% unit-testable.
 */
enum class RichFenceKind {
    Mermaid,
    Svg,
    Html,
    Math,
    Diff,
    Ansi,
    Json,
    Yaml,
    Xml,
    Csv,
    Tsv,
    StackTrace,
}

/**
 * Pure classifier mapping a Markdown fenced code block `(language, code, settled, config)`
 * to a specialized rich renderer or `null` (standard syntax-highlighted [CodexCodeBlock]).
 */
fun classifyRichFence(
    language: String?,
    code: String,
    settled: Boolean,
    config: RenderConfig = RenderConfig(),
): RichFenceKind? {
    if (!settled || code.isBlank()) return null
    val rawLang = FenceInfo.parse(language).language.ifEmpty { null }
    val resolvedLang = rawLang ?: FenceSniff.sniff(code) { candidate ->
        SvgSanitizer.sanitize(candidate) is SvgSanitizeResult.Ok
    }

    val byLang = when (resolvedLang) {
        "mermaid", "mmd" -> if (config.enableDiagramRendering && config.enableRichWebView) RichFenceKind.Mermaid else null
        "svg" -> if (config.enableDiagramRendering) RichFenceKind.Svg else null
        "html", "htm" -> RichFenceKind.Html
        "math", "latex", "tex" -> if (config.enableMathRendering && config.enableRichWebView) RichFenceKind.Math else null
        "diff", "patch", "udiff" -> RichFenceKind.Diff
        "ansi", "console", "terminal", "tty" -> if (config.enableAnsiColors) RichFenceKind.Ansi else null
        "json", "jsonc" -> if (config.enableStructuredTrees) RichFenceKind.Json else null
        "yaml", "yml" -> if (config.enableStructuredTrees) RichFenceKind.Yaml else null
        "xml", "xhtml", "plist" -> if (config.enableStructuredTrees) RichFenceKind.Xml else null
        "csv" -> if (config.enableStructuredTrees) RichFenceKind.Csv else null
        "tsv" -> if (config.enableStructuredTrees) RichFenceKind.Tsv else null
        "stacktrace", "traceback" -> RichFenceKind.StackTrace
        else -> null
    }
    if (byLang != null) return byLang

    // Auto-detect ANSI escape sequences inside unlabelled / text / log / shell output blocks.
    if (config.enableAnsiColors && code.indexOf('\u001B') >= 0 &&
        (rawLang == null || rawLang in setOf("text", "txt", "log", "output", "stdout", "shell", "sh", "bash"))
    ) {
        return RichFenceKind.Ansi
    }

    // Auto-detect structured stack traces in unlabelled / text / log / error blocks.
    if (rawLang == null || rawLang in setOf("text", "txt", "log", "error", "stderr")) {
        if (StackTrace.parse(code, settled = true) is StackTraceResult.Parsed) {
            return RichFenceKind.StackTrace
        }
    }

    return null
}

internal fun RenderStyle.toSvgTheme(): PiSvgTheme = PiSvgTheme(
    background = surfaceCode.toHexRgb(),
    foreground = textPrimary.toHexRgb(),
    accent = accent.toHexRgb(),
    muted = textMuted.toHexRgb(),
)

private fun Color.toHexRgb(): String = String.format("#%06X", 0xFFFFFF and this.toArgb())

internal fun rasterizeSvgString(svg: String, targetWidthPx: Int, density: Float): Bitmap? = runCatching {
    val parsed = SVG.getFromString(svg)
    val docW = parsed.documentWidth.takeIf { it > 0f } ?: parsed.documentViewBox?.width() ?: targetWidthPx.toFloat()
    val docH = parsed.documentHeight.takeIf { it > 0f } ?: parsed.documentViewBox?.height() ?: (targetWidthPx * 0.4f)
    val aspect = (docH / docW).coerceIn(0.08f, 3.0f)
    val maxW = targetWidthPx.coerceIn(120, 1600)
    val renderW = (docW * density).toInt().coerceIn(80, maxW)
    val renderH = (renderW * aspect).toInt().coerceIn(32, 1800)
    parsed.setDocumentWidth(renderW.toFloat())
    parsed.setDocumentHeight(renderH.toFloat())
    val bmp = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    parsed.renderToCanvas(canvas)
    bmp
}.getOrNull()

/**
 * Full-spectrum rich fenced-block dispatcher wiring every engine in `:core-render`:
 * Mermaid 12, MathJax 4, AndroidSVG, Native HTML, Unified Word-Diff, ANSI SGR,
 * JSON/YAML/XML Trees, CSV/TSV Tables, Stack Traces, and Syntax-Highlighted Code.
 */
@Composable
internal fun CodexRichFenceBlock(
    language: String,
    code: String,
    style: RenderStyle,
    streaming: Boolean,
    modifier: Modifier = Modifier,
) {
    val config = LocalRenderConfig.current
    val kind = remember(language, code, streaming, config) {
        classifyRichFence(language = language, code = code, settled = !streaming, config = config)
    }

    when (kind) {
        RichFenceKind.Mermaid -> {
            CodexMermaidBlock(source = code, style = style, modifier = modifier)
            return
        }
        RichFenceKind.Svg -> {
            CodexSvgBlock(source = code, style = style, modifier = modifier)
            return
        }
        RichFenceKind.Html -> {
            CodexHtmlBlock(html = code, style = style, settled = !streaming, modifier = modifier)
            return
        }
        RichFenceKind.Math -> {
            CodexDisplayMathBlock(tex = code, style = style, modifier = modifier)
            return
        }
        RichFenceKind.Diff -> {
            CodexDiffBlock(diffText = code, modifier = modifier)
            return
        }
        RichFenceKind.Ansi -> {
            CodexAnsiBlock(text = code, title = language.ifBlank { "ANSI" }.uppercase(), modifier = modifier)
            return
        }
        RichFenceKind.Json -> {
            val parsed = rememberTreeParse("json", code, settled = true) { JsonTree.parse(code, settled = true) }
            if (parsed is JsonTreeResult.Tree) {
                CodexJsonTreeBlock(source = code, root = parsed.root, style = style, modifier = modifier)
                return
            }
        }
        RichFenceKind.Yaml -> {
            val parsed = rememberTreeParse("yaml", code, settled = true) { YamlTree.parse(code, settled = true) }
            if (parsed is YamlTreeResult.Tree) {
                CodexYamlTreeBlock(source = code, root = parsed.root, style = style, modifier = modifier)
                return
            }
        }
        RichFenceKind.Xml -> {
            val parsed = rememberTreeParse("xml", code, settled = true) { XmlTreeParser.parse(code, settled = true) }
            if (parsed is XmlTreeResult.Tree) {
                CodexXmlTreeBlock(source = code, root = parsed.root, style = style, modifier = modifier)
                return
            }
        }
        RichFenceKind.Csv, RichFenceKind.Tsv -> {
            val fmt = if (kind == RichFenceKind.Tsv) CsvFormat.Tsv else CsvFormat.Csv
            val parsed = remember(code, fmt) { CsvTable.parse(code, fmt, settled = true) }
            if (parsed is CsvParseResult.Table) {
                CodexCsvTableBlock(
                    source = code,
                    table = parsed,
                    formatLabel = if (kind == RichFenceKind.Tsv) "TSV" else "CSV",
                    style = style,
                    modifier = modifier,
                )
                return
            }
        }
        RichFenceKind.StackTrace -> {
            val parsed = remember(code) { StackTrace.parse(code, settled = true) }
            if (parsed is StackTraceResult.Parsed) {
                CodexStackTraceBlock(source = code, trace = parsed.trace, style = style, modifier = modifier)
                return
            }
        }
        null -> Unit
    }

    CodexCodeBlock(
        code = code,
        language = language,
        style = style,
        streaming = streaming,
        modifier = modifier,
    )
}

@Composable
private fun CodexMermaidBlock(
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
    val svgTheme = remember(style) { style.toSvgTheme() }
    val cacheKey = remember(source, svgTheme, targetWidthPx) {
        "mermaid|${svgTheme.hashCode()}|$targetWidthPx|${source.hashCode()}|${source.length}"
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
        val out = runCatching {
            MermaidSvg.renderMermaidDiagram(source = source, widthPx = targetWidthPx, theme = svgTheme)
        }.getOrNull()
        when (out) {
            is RenderMermaidOutput.Raster -> {
                RichBitmapCache.put(cacheKey, out.bitmap)
                RichBlockHeightCache.put(cacheKey, (out.bitmap.height / density.density).coerceIn(80f, 440f))
                bitmap = out.bitmap
            }
            is RenderMermaidOutput.Vector -> {
                val bmp = withContext(Dispatchers.Default) {
                    rasterizeSvgString(out.svg.svg, targetWidthPx, density.density)
                }
                if (bmp != null) {
                    RichBitmapCache.put(cacheKey, bmp)
                    RichBlockHeightCache.put(cacheKey, (bmp.height / density.density).coerceIn(80f, 440f))
                    bitmap = bmp
                } else {
                    failed = true
                }
            }
            else -> failed = true
        }
    }

    if (showLightbox && bitmap != null) {
        RichMediaLightboxDialog(
            title = "Mermaid",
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
                Icon(Lucide.Workflow, null, tint = style.accent, modifier = Modifier.size(13.dp))
                Text(
                    text = "Mermaid",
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
                    text = if (showSource) tr("图表", "Diagram") else tr("源码", "Source"),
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
                    contentDescription = tr("复制源码", "Copy"),
                    tint = if (copied) style.successColor else style.textMuted,
                    modifier = Modifier
                        .size(13.dp)
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("codex-mermaid", source))
                            copied = true
                        },
                )
            }
        }
        HorizontalDivider(color = style.border.copy(alpha = 0.7f), thickness = 0.5.dp)

        when {
            showSource || failed -> {
                CodexCodeBlock(code = source, language = "mermaid", style = style, streaming = false)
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
                        contentDescription = "Mermaid diagram",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 440.dp),
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((rememberedHeightDp ?: 140f).dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tr("正在渲染 Mermaid 图表…", "Rendering Mermaid diagram…"),
                        color = style.textMuted,
                        fontSize = 11.5.sp,
                    )
                }
            }
        }
    }
}

/**
 * Display math (`$$ ... $$` or fenced `math`/`latex`/`tex`) rendered via offline MathJax 4,
 * backed by [RichBitmapCache], [RichBlockHeightCache], [compensateHeightAboveViewport],
 * instant serif Unicode fallback preview ([Latex.toUnicode]), and tap-to-zoom lightbox.
 */
@Composable
internal fun CodexDisplayMathBlock(
    tex: String,
    style: RenderStyle,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val targetWidthPx = remember(screenWidthDp, density) {
        with(density) { (screenWidthDp - 48).coerceAtLeast(220).dp.roundToPx() }
    }
    val svgTheme = remember(style) { style.toSvgTheme() }
    val cacheKey = remember(tex, svgTheme, targetWidthPx) {
        "math|${svgTheme.hashCode()}|$targetWidthPx|${tex.hashCode()}|${tex.length}"
    }
    val rememberedHeightDp = remember(cacheKey) { RichBlockHeightCache.get(cacheKey) }
    val initialBitmap = remember(cacheKey) { RichBitmapCache.get(cacheKey) }

    var bitmap by remember(cacheKey) { mutableStateOf<Bitmap?>(initialBitmap) }
    var failed by remember(cacheKey) { mutableStateOf(false) }
    var showLightbox by remember { mutableStateOf(false) }

    val prettyUnicode = remember(tex) { Latex.toUnicode(tex, display = true)?.takeIf { it.isNotBlank() } ?: tex }

    LaunchedEffect(cacheKey) {
        if (bitmap != null) return@LaunchedEffect
        val out = runCatching {
            MathSvg.renderMathSvg(source = tex, display = true, widthPx = targetWidthPx, theme = svgTheme)
        }.getOrNull()
        when (out) {
            is RenderSvgResult.Ok -> {
                val bmp = withContext(Dispatchers.Default) {
                    rasterizeSvgString(out.svg, targetWidthPx, density.density)
                }
                if (bmp != null) {
                    RichBitmapCache.put(cacheKey, bmp)
                    RichBlockHeightCache.put(cacheKey, (bmp.height / density.density).coerceIn(44f, 240f))
                    bitmap = bmp
                } else {
                    failed = true
                }
            }
            else -> failed = true
        }
    }

    if (showLightbox && bitmap != null) {
        RichMediaLightboxDialog(
            title = "LaTeX",
            bitmap = bitmap!!,
            initialDarkCanvas = style.isDark,
            onDismiss = { showLightbox = false },
        )
    }

    val shape = RoundedCornerShape(style.codeRadius)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .compensateHeightAboveViewport(cacheKey)
            .clip(shape)
            .background(style.surfaceElevated.copy(alpha = 0.65f))
            .border(0.75.dp, style.border, shape)
            .then(
                if (bitmap != null) Modifier.clickable { showLightbox = true } else Modifier,
            )
            .then(
                if (bitmap == null && rememberedHeightDp != null) {
                    Modifier.heightIn(min = rememberedHeightDp.dp)
                } else {
                    Modifier
                },
            )
            .horizontalScrollAxisLock()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> {
                Image(
                    bitmap = remember(bitmap) { bitmap!!.asImageBitmap() },
                    contentDescription = tex,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.heightIn(min = 24.dp, max = 220.dp),
                )
            }
            else -> {
                Text(
                    text = if (failed) prettyUnicode else prettyUnicode,
                    color = style.textPrimary,
                    fontFamily = FontFamily.Serif,
                    fontStyle = FontStyle.Italic,
                    fontSize = (style.bodyFontSize.value * 1.04f).sp,
                    lineHeight = (style.bodyLineHeight.value * 1.05f).sp,
                )
            }
        }
    }
}

/**
 * Interactive collapsible JSON tree viewer (cached via [rememberTreeParse]).
 */
@Composable
private fun CodexJsonTreeBlock(
    source: String,
    root: JsonTreeNode,
    style: RenderStyle,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var showSource by remember(source) { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val expandedPaths = remember(source) { mutableStateMapOf("$" to true) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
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
                    text = "JSON",
                    color = style.textSecondary,
                    fontFamily = style.monoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (showSource) tr("树视图", "Tree") else tr("源码", "Source"),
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
                    contentDescription = tr("复制 JSON", "Copy JSON"),
                    tint = if (copied) style.successColor else style.textMuted,
                    modifier = Modifier
                        .size(13.dp)
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("codex-json", source))
                            copied = true
                        },
                )
            }
        }
        HorizontalDivider(color = style.border.copy(alpha = 0.7f), thickness = 0.5.dp)

        if (showSource) {
            CodexCodeBlock(code = source, language = "json", style = style, streaming = false)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScrollAxisLock()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RenderJsonNode(
                    label = null,
                    node = root,
                    depth = 0,
                    expandedPaths = expandedPaths,
                    style = style,
                    toggleAnchor = toggleAnchor,
                )
            }
        }
    }
}

@Composable
private fun RenderJsonNode(
    label: String?,
    node: JsonTreeNode,
    depth: Int,
    expandedPaths: MutableMap<String, Boolean>,
    style: RenderStyle,
    toggleAnchor: (() -> Unit)?,
) {
    val indent = (depth * 14).dp
    val monoStyle = TextStyle(
        fontFamily = style.monoFontFamily,
        fontSize = (style.codeFontSize.value * 0.94f).sp,
        lineHeight = (style.codeLineHeight.value * 0.94f).sp,
        fontFeatureSettings = "tnum",
    )

    when (node) {
        is JsonObjectNode -> {
            val open = expandedPaths[node.path] ?: (depth < 1)
            Row(
                modifier = Modifier
                    .padding(start = indent)
                    .clickable {
                        toggleAnchor?.invoke()
                        expandedPaths[node.path] = !open
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = style.textMuted,
                    modifier = Modifier.size(12.dp),
                )
                if (label != null) {
                    Text(text = "\"$label\":", style = monoStyle.copy(color = style.syntax.property))
                }
                Text(
                    text = if (open) "{" else "{ ${node.entries.size} }",
                    style = monoStyle.copy(color = style.syntax.punctuation),
                )
            }
            if (open) {
                for (entry in node.entries.take(80)) {
                    RenderJsonNode(entry.key, entry.value, depth + 1, expandedPaths, style, toggleAnchor)
                }
                if (node.entries.size > 80) {
                    Text(
                        text = "… +${node.entries.size - 80} more",
                        style = monoStyle.copy(color = style.textMuted),
                        modifier = Modifier.padding(start = ((depth + 1) * 14).dp),
                    )
                }
            }
        }

        is JsonArrayNode -> {
            val open = expandedPaths[node.path] ?: (depth < 1)
            Row(
                modifier = Modifier
                    .padding(start = indent)
                    .clickable {
                        toggleAnchor?.invoke()
                        expandedPaths[node.path] = !open
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = style.textMuted,
                    modifier = Modifier.size(12.dp),
                )
                if (label != null) {
                    Text(text = "\"$label\":", style = monoStyle.copy(color = style.syntax.property))
                }
                Text(
                    text = if (open) "[" else "[ ${node.items.size} ]",
                    style = monoStyle.copy(color = style.syntax.punctuation),
                )
            }
            if (open) {
                for (item in node.items.take(80)) {
                    RenderJsonNode("[${item.index}]", item.value, depth + 1, expandedPaths, style, toggleAnchor)
                }
                if (node.items.size > 80) {
                    Text(
                        text = "… +${node.items.size - 80} more",
                        style = monoStyle.copy(color = style.textMuted),
                        modifier = Modifier.padding(start = ((depth + 1) * 14).dp),
                    )
                }
            }
        }

        is JsonScalarNode -> {
            val valColor = when (node.kind) {
                JsonScalarKind.String -> style.syntax.string
                JsonScalarKind.Number -> style.syntax.number
                JsonScalarKind.Boolean -> style.syntax.keyword
                JsonScalarKind.Null -> style.textMuted
            }
            val display = if (node.kind == JsonScalarKind.String) "\"${node.text}\"" else node.text
            Row(
                modifier = Modifier.padding(start = indent + 16.dp, top = 1.dp, bottom = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (label != null) {
                    Text(text = "\"$label\":", style = monoStyle.copy(color = style.syntax.property))
                }
                Text(text = display, style = monoStyle.copy(color = valColor))
            }
        }
    }
}

/**
 * Interactive collapsible YAML tree viewer powered by [YamlTree] + [rememberTreeParse].
 */
@Composable
private fun CodexYamlTreeBlock(
    source: String,
    root: YamlTreeNode,
    style: RenderStyle,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var showSource by remember(source) { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val expandedPaths = remember(source) { mutableStateMapOf("$" to true) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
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
                    text = "YAML",
                    color = style.textSecondary,
                    fontFamily = style.monoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (showSource) tr("树视图", "Tree") else tr("源码", "Source"),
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
                    contentDescription = tr("复制 YAML", "Copy YAML"),
                    tint = if (copied) style.successColor else style.textMuted,
                    modifier = Modifier
                        .size(13.dp)
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("codex-yaml", source))
                            copied = true
                        },
                )
            }
        }
        HorizontalDivider(color = style.border.copy(alpha = 0.7f), thickness = 0.5.dp)

        if (showSource) {
            CodexCodeBlock(code = source, language = "yaml", style = style, streaming = false)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScrollAxisLock()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RenderYamlNode(null, root, 0, expandedPaths, style, toggleAnchor)
            }
        }
    }
}

@Composable
private fun RenderYamlNode(
    label: String?,
    node: YamlTreeNode,
    depth: Int,
    expandedPaths: MutableMap<String, Boolean>,
    style: RenderStyle,
    toggleAnchor: (() -> Unit)?,
) {
    val indent = (depth * 14).dp
    val monoStyle = TextStyle(
        fontFamily = style.monoFontFamily,
        fontSize = (style.codeFontSize.value * 0.94f).sp,
        lineHeight = (style.codeLineHeight.value * 0.94f).sp,
        fontFeatureSettings = "tnum",
    )

    when (node) {
        is YamlMapNode -> {
            val open = expandedPaths[node.path] ?: (depth < 1)
            Row(
                modifier = Modifier
                    .padding(start = indent)
                    .clickable {
                        toggleAnchor?.invoke()
                        expandedPaths[node.path] = !open
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = style.textMuted,
                    modifier = Modifier.size(12.dp),
                )
                if (label != null) {
                    Text(text = "$label:", style = monoStyle.copy(color = style.syntax.property))
                }
                Text(
                    text = if (open) "{${node.entries.size}}" else "{ ${node.entries.size} keys }",
                    style = monoStyle.copy(color = style.syntax.punctuation),
                )
            }
            if (open) {
                for (entry in node.entries.take(80)) {
                    RenderYamlNode(entry.key, entry.value, depth + 1, expandedPaths, style, toggleAnchor)
                }
            }
        }

        is YamlListNode -> {
            val open = expandedPaths[node.path] ?: (depth < 1)
            Row(
                modifier = Modifier
                    .padding(start = indent)
                    .clickable {
                        toggleAnchor?.invoke()
                        expandedPaths[node.path] = !open
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = style.textMuted,
                    modifier = Modifier.size(12.dp),
                )
                if (label != null) {
                    Text(text = "$label:", style = monoStyle.copy(color = style.syntax.property))
                }
                Text(
                    text = if (open) "[${node.items.size}]" else "[ ${node.items.size} items ]",
                    style = monoStyle.copy(color = style.syntax.punctuation),
                )
            }
            if (open) {
                for (item in node.items.take(80)) {
                    RenderYamlNode("[${item.index}]", item.value, depth + 1, expandedPaths, style, toggleAnchor)
                }
            }
        }

        is YamlScalarNode -> {
            val valColor = when (node.kind) {
                YamlScalarKind.String -> style.syntax.string
                YamlScalarKind.Number -> style.syntax.number
                YamlScalarKind.Boolean -> style.syntax.keyword
                YamlScalarKind.Null -> style.textMuted
            }
            Row(
                modifier = Modifier.padding(start = indent + 16.dp, top = 1.dp, bottom = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (label != null) {
                    Text(text = "$label:", style = monoStyle.copy(color = style.syntax.property))
                }
                Text(text = node.text, style = monoStyle.copy(color = valColor))
            }
        }
    }
}

/**
 * Interactive collapsible XML tree viewer powered by [XmlTreeParser] + [rememberTreeParse].
 */
@Composable
private fun CodexXmlTreeBlock(
    source: String,
    root: XmlNode,
    style: RenderStyle,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var showSource by remember(source) { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val expandedPaths = remember(source) { mutableStateMapOf(root.path to true) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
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
                    text = "XML",
                    color = style.textSecondary,
                    fontFamily = style.monoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (showSource) tr("树视图", "Tree") else tr("源码", "Source"),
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
                    contentDescription = tr("复制 XML", "Copy XML"),
                    tint = if (copied) style.successColor else style.textMuted,
                    modifier = Modifier
                        .size(13.dp)
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("codex-xml", source))
                            copied = true
                        },
                )
            }
        }
        HorizontalDivider(color = style.border.copy(alpha = 0.7f), thickness = 0.5.dp)

        if (showSource) {
            CodexCodeBlock(code = source, language = "xml", style = style, streaming = false)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScrollAxisLock()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RenderXmlNode(root, 0, expandedPaths, style, toggleAnchor)
            }
        }
    }
}

@Composable
private fun RenderXmlNode(
    node: XmlNode,
    depth: Int,
    expandedPaths: MutableMap<String, Boolean>,
    style: RenderStyle,
    toggleAnchor: (() -> Unit)?,
) {
    val indent = (depth * 14).dp
    val monoStyle = TextStyle(
        fontFamily = style.monoFontFamily,
        fontSize = (style.codeFontSize.value * 0.94f).sp,
        lineHeight = (style.codeLineHeight.value * 0.94f).sp,
    )
    val hasChildren = node.children.isNotEmpty()
    val open = expandedPaths[node.path] ?: (depth < 1)
    val attrsText = remember(node.attributes) {
        if (node.attributes.isEmpty()) ""
        else node.attributes.take(4).joinToString(" ", prefix = " ") { "${it.name}=\"${it.value}\"" } +
            if (node.attributes.size > 4) " …" else ""
    }

    Row(
        modifier = Modifier
            .padding(start = indent)
            .then(
                if (hasChildren) {
                    Modifier.clickable {
                        toggleAnchor?.invoke()
                        expandedPaths[node.path] = !open
                    }
                } else {
                    Modifier
                },
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (hasChildren) {
            Icon(
                imageVector = if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = style.textMuted,
                modifier = Modifier.size(12.dp),
            )
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Text(text = "<${node.name}", style = monoStyle.copy(color = style.syntax.keyword))
        if (attrsText.isNotEmpty()) {
            Text(text = attrsText, style = monoStyle.copy(color = style.syntax.property))
        }
        Text(
            text = if (!hasChildren && node.text == null) "/>" else ">",
            style = monoStyle.copy(color = style.syntax.punctuation),
        )
        if (!node.text.isNullOrBlank()) {
            Text(text = node.text, style = monoStyle.copy(color = style.syntax.string))
        }
        if (hasChildren && !open) {
            Text(text = "… (${node.children.size})", style = monoStyle.copy(color = style.textMuted))
        }
    }

    if (hasChildren && open) {
        for (child in node.children.take(80)) {
            RenderXmlNode(child, depth + 1, expandedPaths, style, toggleAnchor)
        }
    }
}

/**
 * Publication-grade CSV/TSV table viewer with zebra rows, numeric right-alignment,
 * tabular numerals, horizontal axis lock, and Source toggle.
 */
@Composable
private fun CodexCsvTableBlock(
    source: String,
    table: CsvParseResult.Table,
    formatLabel: String,
    style: RenderStyle,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var showSource by remember(source) { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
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
        DisableSelection {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(style.surfaceElevated.copy(alpha = 0.78f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.Table, null, tint = style.accent, modifier = Modifier.size(13.dp))
                Text(
                    text = "$formatLabel · ${table.rows.size}×${table.columnCount}",
                    color = style.textSecondary,
                    fontFamily = style.monoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (showSource) tr("表格", "Table") else tr("源码", "Source"),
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
                    contentDescription = tr("复制", "Copy"),
                    tint = if (copied) style.successColor else style.textMuted,
                    modifier = Modifier
                        .size(13.dp)
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("codex-csv", source))
                            copied = true
                        },
                )
            }
        }
        HorizontalDivider(color = style.border.copy(alpha = 0.7f), thickness = 0.5.dp)

        if (showSource) {
            CodexCodeBlock(code = source, language = formatLabel.lowercase(), style = style, streaming = false)
        } else {
            val cols = table.columnCount.coerceAtMost(24)
            val numericCols = remember(table, cols) {
                BooleanArray(cols) { c ->
                    val sample = table.rows.take(20).mapNotNull { it.getOrNull(c)?.trim() }.filter { it.isNotEmpty() }
                    sample.isNotEmpty() && sample.all { it.toDoubleOrNull() != null || it.endsWith("%") && it.dropLast(1).toDoubleOrNull() != null }
                }
            }
            val colWidths = remember(table, cols) {
                IntArray(cols) { c ->
                    var maxLen = table.header.getOrNull(c)?.length ?: 4
                    for (r in table.rows.take(50)) {
                        val l = r.getOrNull(c)?.length ?: 0
                        if (l > maxLen) maxLen = l
                    }
                    (maxLen * 8 + 26).coerceIn(72, 220)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScrollAxisLock()
                    .horizontalScroll(rememberScrollState()),
            ) {
                Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(style.surfaceElevated),
                    ) {
                        for (c in 0 until cols) {
                            Box(
                                modifier = Modifier
                                    .width(colWidths[c].dp)
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = table.header.getOrNull(c).orEmpty(),
                                    color = style.textPrimary,
                                    fontFamily = style.bodyFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = if (numericCols[c]) TextAlign.End else TextAlign.Start,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = style.border, thickness = 0.75.dp)
                    table.rows.take(60).forEachIndexed { idx, row ->
                        if (idx > 0) HorizontalDivider(color = style.border.copy(alpha = 0.45f), thickness = 0.5.dp)
                        val zebra = if (idx % 2 == 1) style.surfaceElevated.copy(alpha = 0.35f) else Color.Transparent
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(zebra),
                        ) {
                            for (c in 0 until cols) {
                                Box(
                                    modifier = Modifier
                                        .width(colWidths[c].dp)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = row.getOrNull(c).orEmpty(),
                                        color = style.textPrimary,
                                        fontFamily = if (numericCols[c]) style.monoFontFamily else style.bodyFontFamily,
                                        fontSize = 12.sp,
                                        textAlign = if (numericCols[c]) TextAlign.End else TextAlign.Start,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                    if (table.rows.size > 60) {
                        Text(
                            text = tr("仅展示前 60 行（共 ${table.rows.size} 行）", "Showing first 60 of ${table.rows.size} rows"),
                            color = style.textMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Structured multi-dialect Stack Trace card (Java/Kotlin, JS/TS, Python, Rust, Go)
 * with danger-accented exception header, collapsible frames, and source copy.
 */
@Composable
private fun CodexStackTraceBlock(
    source: String,
    trace: ParsedStackTrace,
    style: RenderStyle,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var expanded by remember(source) { mutableStateOf(trace.frames.size <= 6) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }

    val shape = RoundedCornerShape(style.codeRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(style.surfaceCode)
            .border(0.75.dp, style.dangerColor.copy(alpha = 0.42f), shape),
    ) {
        DisableSelection {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(style.dangerColor.copy(alpha = if (style.isDark) 0.14f else 0.09f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(Lucide.ShieldAlert, null, tint = style.dangerColor, modifier = Modifier.size(14.dp))
                Text(
                    text = trace.exceptionType?.takeIf { it.isNotBlank() } ?: trace.kind.displayName,
                    color = style.dangerColor,
                    fontFamily = style.monoFontFamily,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = trace.kind.displayName,
                    color = style.textMuted,
                    fontSize = 10.sp,
                )
                Icon(
                    imageVector = if (copied) Lucide.Check else Lucide.Copy,
                    contentDescription = tr("复制堆栈", "Copy trace"),
                    tint = if (copied) style.successColor else style.textMuted,
                    modifier = Modifier
                        .size(13.dp)
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("codex-trace", source))
                            copied = true
                        },
                )
            }
        }

        if (!trace.message.isNullOrBlank()) {
            Text(
                text = trace.message,
                color = style.textPrimary,
                fontFamily = style.bodyFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            )
        }

        if (trace.frames.isNotEmpty()) {
            HorizontalDivider(color = style.border.copy(alpha = 0.65f), thickness = 0.5.dp)
            val shown = if (expanded) trace.frames else trace.frames.take(6)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScrollAxisLock()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                for (frame in shown) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = frame.function ?: frame.raw,
                            color = style.syntax.function,
                            fontFamily = style.monoFontFamily,
                            fontSize = 11.5.sp,
                            softWrap = false,
                        )
                        if (frame.file != null) {
                            val loc = if (frame.line != null) "${frame.file}:${frame.line}" else frame.file
                            Text(
                                text = loc,
                                color = style.textMuted,
                                fontFamily = style.monoFontFamily,
                                fontSize = 11.sp,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
            if (trace.frames.size > 6) {
                DisableSelection {
                    HorizontalDivider(color = style.border.copy(alpha = 0.55f), thickness = 0.5.dp)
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
                                tr("收起堆栈帧", "Collapse frames")
                            } else {
                                tr("展开其余 ${trace.frames.size - 6} 帧", "Show ${trace.frames.size - 6} more frames")
                            },
                            color = style.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}
