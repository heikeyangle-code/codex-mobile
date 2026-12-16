package app.codex.ui.workspace

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.codex.core.i18n.tr
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Bug
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.X
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.roundToInt

/**
 * Captured DOM inspection target produced by Deck 2's In-App Browser Annotate Mode.
 */
data class BrowserPickedElement(
    val number: Int,
    val url: String,
    val selector: String,
    val tag: String,
    val text: String,
    val computedFontSize: String,
    val computedColor: String,
    val note: String = "",
    val targetFontSize: String = computedFontSize,
    val targetColor: String = computedColor,
)

private data class BrowserLogEntry(
    val level: String,
    val message: String,
)

private val ANNOTATE_BRIDGE_JS = """
(function() {
  if (window.__codexAnnotateInstalled) return;
  window.__codexAnnotateInstalled = true;
  window.__codexAnnotateActive = false;
  window.__codexBadgeCount = 0;

  var box = document.createElement('div');
  box.id = '__codex_annotate_box';
  box.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483646;border:2px solid #339CFF;background:rgba(51,156,255,0.14);border-radius:6px;display:none;';
  document.documentElement.appendChild(box);

  window.__codexClearBadges = function() {
    window.__codexBadgeCount = 0;
    document.querySelectorAll('.__codex_num_badge').forEach(function(n){ n.remove(); });
    box.style.display = 'none';
  };

  function cssPath(el) {
    if (!el || el.nodeType !== 1) return '';
    if (el.id) return '#' + el.id;
    var parts = [];
    var cur = el;
    while (cur && cur.nodeType === 1 && parts.length < 4) {
      var seg = cur.tagName.toLowerCase();
      if (cur.className && typeof cur.className === 'string') {
        var cls = cur.className.trim().split(/\s+/).filter(Boolean).slice(0, 2);
        if (cls.length) seg += '.' + cls.join('.');
      }
      parts.unshift(seg);
      cur = cur.parentElement;
    }
    return parts.join(' > ');
  }

  window.__codexPickAt = function(clientX, clientY, commitBadge) {
    var el = document.elementFromPoint(clientX, clientY);
    if (!el || el.id === '__codex_annotate_box' || el.classList.contains('__codex_num_badge')) return;
    var r = el.getBoundingClientRect();
    box.style.left = r.left + 'px';
    box.style.top = r.top + 'px';
    box.style.width = r.width + 'px';
    box.style.height = r.height + 'px';
    box.style.display = 'block';
    if (commitBadge) {
      window.__codexBadgeCount = (window.__codexBadgeCount || 0) + 1;
      var num = window.__codexBadgeCount;
      var badge = document.createElement('div');
      badge.className = '__codex_num_badge';
      badge.textContent = String(num);
      badge.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483647;width:22px;height:22px;border-radius:11px;background:#339CFF;color:#fff;font:700 12px/22px system-ui;text-align:center;box-shadow:0 2px 6px rgba(0,0,0,0.35);left:' + Math.max(2, r.left - 8) + 'px;top:' + Math.max(2, r.top - 8) + 'px;';
      document.documentElement.appendChild(badge);
      var cs = window.getComputedStyle(el);
      if (window.CodexAnnotateBridge) {
        window.CodexAnnotateBridge.onElementPicked(
          num,
          window.location.href,
          cssPath(el),
          el.tagName.toLowerCase(),
          (el.innerText || '').trim().slice(0, 120),
          cs.fontSize || '',
          cs.color || ''
        );
      }
    }
  };

  document.addEventListener('click', function(ev) {
    if (!window.__codexAnnotateActive) return;
    ev.preventDefault();
    ev.stopPropagation();
    window.__codexPickAt(ev.clientX, ev.clientY, true);
  }, true);
})();
""".trimIndent()

/**
 * Deck 2 Lazy On-Demand In-App Browser with compact URL bar, 2x Optical Magnifier Loupe,
 * Multi-Pin Switcher, annotated screenshot attachment, Find in Page, and Console Log drawer.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CodexBrowserAnnotatePane(
    url: String,
    activeCwd: String? = null,
    annotateEnabled: Boolean,
    desktopMode: Boolean,
    haptics: CodexHaptics,
    onUrlChange: (String) -> Unit,
    onToggleAnnotate: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onOpenTerminal: () -> Unit = {},
    onAttachScreenshotToChat: (String) -> Unit,
    onSendAnnotationToChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val density = LocalDensity.current
    var urlInput by remember(url) { mutableStateOf(url) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val pickedList = remember { mutableStateListOf<BrowserPickedElement>() }
    var activePickedIndex by remember { mutableIntStateOf(-1) }
    var adjustNote by remember { mutableStateOf("") }
    var targetFontSize by remember { mutableStateOf("") }
    var targetColor by remember { mutableStateOf("") }

    var loupeTouchPos by remember { mutableStateOf<Offset?>(null) }
    var loupeBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var showToolsBar by remember { mutableStateOf(false) }
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var showConsoleDrawer by remember { mutableStateOf(false) }
    val consoleLogs = remember { mutableStateListOf<BrowserLogEntry>() }

    var mainFrameError by remember { mutableStateOf<String?>(null) }
    var scanNonce by remember { mutableIntStateOf(0) }
    var scanningPreview by remember { mutableStateOf(false) }
    var liveLocalPorts by remember { mutableStateOf<List<Int>>(emptyList()) }
    var localHtmlFiles by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    LaunchedEffect(mainFrameError, scanNonce, activeCwd) {
        if (mainFrameError != null) {
            scanningPreview = true
            val (ports, htmls) = withContext(Dispatchers.IO) {
                val detectedPorts = probeActiveLocalPorts()
                val detectedHtmls = scanWorkspaceHtmlFiles(ctx, activeCwd)
                detectedPorts to detectedHtmls
            }
            liveLocalPorts = ports
            localHtmlFiles = htmls
            scanningPreview = false
        }
    }

    fun saveActivePinDraft() {
        if (activePickedIndex in pickedList.indices) {
            val cur = pickedList[activePickedIndex]
            pickedList[activePickedIndex] = cur.copy(
                note = adjustNote.trim(),
                targetFontSize = targetFontSize,
                targetColor = targetColor,
            )
        }
    }

    fun selectPin(index: Int) {
        if (index !in pickedList.indices) return
        saveActivePinDraft()
        activePickedIndex = index
        val el = pickedList[index]
        adjustNote = el.note
        targetFontSize = el.targetFontSize
        targetColor = el.targetColor
    }

    LaunchedEffect(url, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        val dest = normalizeUrl(url)
        if (wv.url != dest) {
            mainFrameError = null
            wv.loadUrl(dest)
        }
    }

    LaunchedEffect(annotateEnabled, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        wv.evaluateJavascript(ANNOTATE_BRIDGE_JS, null)
        wv.evaluateJavascript(
            "window.__codexAnnotateActive = $annotateEnabled; if (!$annotateEnabled && window.__codexClearBadges) { window.__codexClearBadges(); }",
            null,
        )
        if (!annotateEnabled) {
            loupeTouchPos = null
            loupeBitmap = null
        }
    }

    LaunchedEffect(desktopMode, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        wv.settings.userAgentString = if (desktopMode) {
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        } else {
            null
        }
        wv.settings.useWideViewPort = desktopMode
        wv.settings.loadWithOverviewMode = desktopMode
        wv.reload()
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
            webViewRef = null
            loupeBitmap = null
        }
    }

    fun sendAllAnnotationsWithScreenshot() {
        saveActivePinDraft()
        val wv = webViewRef
        val savedPng = if (wv != null && wv.width > 0 && wv.height > 0) {
            captureWebViewScreenshotToCodex(ctx, wv)
        } else null
        if (savedPng != null) {
            onAttachScreenshotToChat(savedPng)
        }
        val prompt = buildString {
            appendLine("[Browser Visual Annotations (${pickedList.size})]")
            pickedList.forEach { el ->
                appendLine("${el.number}. <${el.tag}> `${el.selector}` (${el.url})")
                if (el.text.isNotBlank()) appendLine("   Text: \"${el.text}\"")
                if (el.targetFontSize != el.computedFontSize) appendLine("   Font size: ${el.computedFontSize} -> ${el.targetFontSize}")
                if (el.targetColor != el.computedColor) appendLine("   Color: ${el.computedColor} -> ${el.targetColor}")
                if (el.note.isNotBlank()) appendLine("   Note: ${el.note}")
            }
        }.trim()
        haptics.approveConfirm()
        onSendAnnotationToChat(prompt)
        pickedList.clear()
        activePickedIndex = -1
        adjustNote = ""
        webViewRef?.evaluateJavascript("if (window.__codexClearBadges) window.__codexClearBadges();", null)
    }

    Column(modifier = modifier.fillMaxSize().background(p.bg)) {
        // Sleek Single-Row Mobile Browser Address Bar (zero cramped 8-icon toolbar, zero overlapping overlays)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceWell)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(codexSquircle(11.dp))
                    .background(p.surface)
                    .border(0.5.dp, p.borderLight, codexSquircle(11.dp))
                    .clickable {
                        mainFrameError = null
                        val dest = normalizeUrl(urlInput)
                        onUrlChange(dest)
                        webViewRef?.loadUrl(dest)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.RefreshCw, tr("刷新", "Reload"), tint = p.inkSecondary, modifier = Modifier.size(15.dp))
            }

            CodexInsetField(
                value = urlInput,
                onValueChange = { urlInput = it },
                placeholder = "http://127.0.0.1:3000",
                minHeight = 38.dp,
                clearable = true,
                modifier = Modifier.weight(1f),
            )

            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(codexSquircle(11.dp))
                    .background(if (annotateEnabled) p.accentSoft else p.surface)
                    .border(0.6.dp, if (annotateEnabled) p.accent else p.borderLight, codexSquircle(11.dp))
                    .clickable {
                        haptics.swipeDetent(!annotateEnabled)
                        onToggleAnnotate()
                    }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Lucide.Crosshair,
                    tr("批注", "Annotate"),
                    tint = if (annotateEnabled) p.accent else p.inkSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }

            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(codexSquircle(11.dp))
                    .background(
                        when {
                            consoleLogs.isNotEmpty() -> p.dangerSoft
                            showToolsBar -> p.accentSoft
                            else -> p.surface
                        },
                    )
                    .border(
                        0.6.dp,
                        when {
                            consoleLogs.isNotEmpty() -> p.danger.copy(alpha = 0.4f)
                            showToolsBar -> p.accent
                            else -> p.borderLight
                        },
                        codexSquircle(11.dp),
                    )
                    .clickable { showToolsBar = !showToolsBar }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Lucide.SlidersHorizontal,
                        tr("工具", "Tools"),
                        tint = when {
                            consoleLogs.isNotEmpty() -> p.danger
                            showToolsBar -> p.accent
                            else -> p.inkSecondary
                        },
                        modifier = Modifier.size(15.dp),
                    )
                    if (consoleLogs.isNotEmpty()) {
                        Text(
                            text = consoleLogs.size.toString(),
                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                            color = p.danger,
                        )
                    }
                }
            }
        }

        // Expandable Browser Tools Strip (Back/Forward/Go/Find/Console/Viewport — never crowds the URL bar)
        AnimatedVisibility(visible = showToolsBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(onClick = { webViewRef?.goBack() }, modifier = Modifier.size(36.dp)) {
                    Icon(Lucide.ArrowLeft, tr("后退", "Back"), tint = p.inkSecondary, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { webViewRef?.goForward() }, modifier = Modifier.size(36.dp)) {
                    Icon(Lucide.ArrowRight, tr("前进", "Forward"), tint = p.inkSecondary, modifier = Modifier.size(16.dp))
                }
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(codexSquircle(9.dp))
                        .background(p.ctaBg)
                        .clickable {
                            val dest = normalizeUrl(urlInput)
                            mainFrameError = null
                            onUrlChange(dest)
                            webViewRef?.loadUrl(dest)
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(tr("访问", "Go"), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = p.ctaInk)
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { showFindBar = !showFindBar }, modifier = Modifier.size(36.dp)) {
                    Icon(Lucide.Search, tr("查找", "Find"), tint = if (showFindBar) p.accent else p.inkSecondary, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { showConsoleDrawer = !showConsoleDrawer }, modifier = Modifier.size(36.dp)) {
                    Icon(Lucide.Bug, tr("控制台", "Console"), tint = if (consoleLogs.isNotEmpty() || showConsoleDrawer) p.danger else p.inkSecondary, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onToggleDesktopMode, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (desktopMode) Lucide.Monitor else Lucide.Smartphone,
                        contentDescription = tr("桌面视图", "Desktop viewport"),
                        tint = if (desktopMode) p.accent else p.inkSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Find in Page Bar
        AnimatedVisibility(visible = showFindBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CodexInsetField(
                    value = findQuery,
                    onValueChange = {
                        findQuery = it
                        if (it.isBlank()) webViewRef?.clearMatches() else webViewRef?.findAllAsync(it)
                    },
                    placeholder = tr("页内查找…", "Find in page…"),
                    minHeight = 34.dp,
                    monospace = false,
                    clearable = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { webViewRef?.findNext(false) }, modifier = Modifier.size(28.dp)) {
                    Icon(Lucide.ArrowUp, null, tint = p.inkSecondary, modifier = Modifier.size(14.dp))
                }
                IconButton(onClick = { webViewRef?.findNext(true) }, modifier = Modifier.size(28.dp)) {
                    Icon(Lucide.ArrowDown, null, tint = p.inkSecondary, modifier = Modifier.size(14.dp))
                }
                IconButton(
                    onClick = {
                        showFindBar = false
                        findQuery = ""
                        webViewRef?.clearMatches()
                    },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(Lucide.X, null, tint = p.inkMuted, modifier = Modifier.size(14.dp))
                }
            }
        }

        // Lazy WebView Surface + 2x Optical Magnifier Loupe Overlay
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { viewCtx ->
                    WebView(viewCtx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = true
                        settings.allowContentAccess = true
                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                                if (cm != null && (cm.messageLevel() == ConsoleMessage.MessageLevel.ERROR || cm.messageLevel() == ConsoleMessage.MessageLevel.WARNING)) {
                                    post {
                                        if (consoleLogs.size > 60) consoleLogs.removeAt(0)
                                        consoleLogs += BrowserLogEntry(cm.messageLevel().name, "${cm.message()} (${cm.sourceId().substringAfterLast('/')}:${cm.lineNumber()})")
                                    }
                                }
                                return super.onConsoleMessage(cm)
                            }
                        }
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onElementPicked(
                                    num: Int,
                                    pageUrl: String,
                                    selector: String,
                                    tag: String,
                                    text: String,
                                    fontSize: String,
                                    color: String,
                                ) {
                                    post {
                                        haptics.loupeSnap()
                                        saveActivePinDraft()
                                        val el = BrowserPickedElement(
                                            number = num,
                                            url = pageUrl,
                                            selector = selector,
                                            tag = tag,
                                            text = text,
                                            computedFontSize = fontSize,
                                            computedColor = color,
                                        )
                                        pickedList += el
                                        activePickedIndex = pickedList.lastIndex
                                        targetFontSize = fontSize
                                        targetColor = color
                                        adjustNote = ""
                                    }
                                }
                            },
                            "CodexAnnotateBridge",
                        )
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, startedUrl: String?, favicon: Bitmap?) {
                                post { mainFrameError = null }
                            }

                            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                if (!loadedUrl.isNullOrBlank()) {
                                    urlInput = loadedUrl
                                    onUrlChange(loadedUrl)
                                }
                                view?.evaluateJavascript(ANNOTATE_BRIDGE_JS, null)
                                view?.evaluateJavascript("window.__codexAnnotateActive = $annotateEnabled;", null)
                            }

                            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                if (request != null && error != null) {
                                    post {
                                        if (request.isForMainFrame) {
                                            mainFrameError = error.description?.toString()?.takeIf { it.isNotBlank() }
                                                ?: "ERR_CONNECTION_REFUSED"
                                        } else {
                                            if (consoleLogs.size > 60) consoleLogs.removeAt(0)
                                            consoleLogs += BrowserLogEntry("NET", "${error.description} · ${request.url}")
                                        }
                                    }
                                }
                            }

                            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                                if (request != null && errorResponse != null) {
                                    post {
                                        if (consoleLogs.size > 60) consoleLogs.removeAt(0)
                                        consoleLogs += BrowserLogEntry("HTTP ${errorResponse.statusCode}", request.url.toString())
                                    }
                                }
                            }
                        }
                        loadUrl(normalizeUrl(url))
                        webViewRef = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Native Codex Preview Launcher overlay (eliminates ugly Android dead-robot ERR_CONNECTION_REFUSED page)
            if (mainFrameError != null) {
                CodexPreviewLauncherOverlay(
                    failedUrl = urlInput.ifBlank { url },
                    errorCode = mainFrameError.orEmpty(),
                    scanning = scanningPreview,
                    livePorts = liveLocalPorts,
                    localHtmlFiles = localHtmlFiles,
                    onOpenUrl = { dest ->
                        mainFrameError = null
                        urlInput = dest
                        onUrlChange(dest)
                        webViewRef?.loadUrl(dest)
                    },
                    onRetry = {
                        mainFrameError = null
                        webViewRef?.loadUrl(normalizeUrl(urlInput.ifBlank { url }))
                    },
                    onRescan = { scanNonce++ },
                    onOpenTerminal = onOpenTerminal,
                )
            }

            if (annotateEnabled && mainFrameError == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(webViewRef) {
                            detectDragGestures(
                                onDragStart = { pos ->
                                    loupeTouchPos = pos
                                    val wv = webViewRef
                                    if (wv != null && wv.width > 0 && wv.height > 0) {
                                        loupeBitmap = runCatching {
                                            Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888).also { bmp ->
                                                wv.draw(AndroidCanvas(bmp))
                                            }
                                        }.getOrNull()
                                        val cssX = (pos.x / density.density).roundToInt()
                                        val cssY = (pos.y / density.density).roundToInt()
                                        wv.evaluateJavascript("if (window.__codexPickAt) window.__codexPickAt($cssX, $cssY, false);", null)
                                    }
                                },
                                onDragEnd = {
                                    val pos = loupeTouchPos
                                    val wv = webViewRef
                                    if (pos != null && wv != null) {
                                        val cssX = (pos.x / density.density).roundToInt()
                                        val cssY = (pos.y / density.density).roundToInt()
                                        wv.evaluateJavascript("if (window.__codexPickAt) window.__codexPickAt($cssX, $cssY, true);", null)
                                    }
                                    loupeTouchPos = null
                                    loupeBitmap = null
                                },
                                onDragCancel = {
                                    loupeTouchPos = null
                                    loupeBitmap = null
                                },
                                onDrag = { change, _ ->
                                    val pos = change.position
                                    loupeTouchPos = pos
                                    val cssX = (pos.x / density.density).roundToInt()
                                    val cssY = (pos.y / density.density).roundToInt()
                                    webViewRef?.evaluateJavascript("if (window.__codexPickAt) window.__codexPickAt($cssX, $cssY, false);", null)
                                },
                            )
                        },
                )

                val touch = loupeTouchPos
                val snap = loupeBitmap
                if (touch != null && snap != null) {
                    val loupeDiameterDp = 112.dp
                    val loupePx = with(density) { loupeDiameterDp.roundToPx() }
                    val liftPx = with(density) { 96.dp.roundToPx() }
                    val offsetX = (touch.x.roundToInt() - loupePx / 2).coerceAtLeast(8)
                    val offsetY = (touch.y.roundToInt() - loupePx / 2 - liftPx).coerceAtLeast(8)

                    Box(
                        modifier = Modifier
                            .offset { IntOffset(offsetX, offsetY) }
                            .size(loupeDiameterDp)
                            .clip(CircleShape)
                            .background(p.surfaceElevated)
                            .border(2.dp, p.accent, CircleShape),
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val srcSize = (loupePx / 2).coerceAtLeast(16)
                            val srcX = (touch.x.roundToInt() - srcSize / 2).coerceIn(0, (snap.width - srcSize).coerceAtLeast(0))
                            val srcY = (touch.y.roundToInt() - srcSize / 2).coerceIn(0, (snap.height - srcSize).coerceAtLeast(0))
                            drawImage(
                                image = snap.asImageBitmap(),
                                srcOffset = IntOffset(srcX, srcY),
                                srcSize = IntSize(
                                    srcSize.coerceAtMost(snap.width - srcX).coerceAtLeast(1),
                                    srcSize.coerceAtMost(snap.height - srcY).coerceAtLeast(1),
                                ),
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            )
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            drawLine(Color(0xFF339CFF), Offset(cx - 12f, cy), Offset(cx + 12f, cy), strokeWidth = 2f)
                            drawLine(Color(0xFF339CFF), Offset(cx, cy - 12f), Offset(cx, cy + 12f), strokeWidth = 2f)
                        }
                    }
                }
            }
        }

        // Console & Network Error Log Mini-Drawer (with Clear + Send to Codex)
        AnimatedVisibility(visible = showConsoleDrawer) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceElevated)
                    .border(0.5.dp, p.danger.copy(alpha = 0.35f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = tr("控制台与网络错误 (${consoleLogs.size})", "Console & Network Errors (${consoleLogs.size})"),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = p.danger,
                        modifier = Modifier.weight(1f),
                    )
                    if (consoleLogs.isNotEmpty()) {
                        Text(
                            text = tr("清空", "Clear"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                            modifier = Modifier
                                .clip(codexSquircle(CodexRadii.Button))
                                .clickable { consoleLogs.clear() }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                        Text(
                            text = tr("送给 Codex", "Send to Codex"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.accent,
                            modifier = Modifier
                                .clip(codexSquircle(CodexRadii.Button))
                                .background(p.accentSoft)
                                .clickable {
                                    val report = buildString {
                                        appendLine("[Browser Console & Network Errors on $url]")
                                        consoleLogs.takeLast(15).forEach { log ->
                                            appendLine("- [${log.level}] ${log.message}")
                                        }
                                    }.trim()
                                    onSendAnnotationToChat(report)
                                    showConsoleDrawer = false
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Icon(Lucide.X, null, tint = p.inkMuted, modifier = Modifier.size(15.dp).clickable { showConsoleDrawer = false })
                }
                if (consoleLogs.isEmpty()) {
                    Text(tr("暂无控制台或网络报错", "No console or network errors captured"), style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 120.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        consoleLogs.takeLast(20).forEach { entry ->
                            Text("[${entry.level}] ${entry.message}", style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.inkSecondary)
                        }
                    }
                }
            }
        }

        // Multi-Element Adjust & Annotate Bottom Drawer with Pin Switcher
        AnimatedVisibility(visible = pickedList.isNotEmpty()) {
            val active = pickedList.getOrNull(activePickedIndex) ?: pickedList.lastOrNull()
            if (active != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.surfaceElevated)
                        .border(0.5.dp, p.accent.copy(alpha = 0.45f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pickedList.forEachIndexed { idx, el ->
                            val isSel = idx == activePickedIndex
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (isSel) p.accent else p.surfaceWell)
                                    .border(0.5.dp, if (isSel) p.accent else p.border, CircleShape)
                                    .clickable { selectPin(idx) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = el.number.toString(),
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                    color = if (isSel) Color.White else p.inkSecondary,
                                )
                            }
                        }
                        Text(
                            text = "${active.tag} · ${active.selector}",
                            style = CodexTabularMonoStyle,
                            color = p.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            Lucide.X,
                            null,
                            tint = p.inkMuted,
                            modifier = Modifier.size(16.dp).clickable {
                                pickedList.clear()
                                activePickedIndex = -1
                                webViewRef?.evaluateJavascript("if (window.__codexClearBadges) window.__codexClearBadges();", null)
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CodexInsetField(
                            value = targetFontSize,
                            onValueChange = { targetFontSize = it },
                            placeholder = tr("字号目标 (如 16px)", "Font size"),
                            minHeight = 36.dp,
                            modifier = Modifier.weight(1f),
                        )
                        CodexInsetField(
                            value = targetColor,
                            onValueChange = { targetColor = it },
                            placeholder = tr("颜色目标", "Color"),
                            minHeight = 36.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CodexInsetField(
                            value = adjustNote,
                            onValueChange = { adjustNote = it },
                            placeholder = tr("视觉修改意见（自动附带截图）…", "Visual note (attaches screenshot)…"),
                            minHeight = 38.dp,
                            monospace = false,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = { sendAllAnnotationsWithScreenshot() },
                            colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                            shape = codexSquircle(CodexRadii.Button),
                        ) {
                            Icon(Lucide.Send, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr("发送", "Send"))
                        }
                    }
                }
            }
        }
    }
}

private fun captureWebViewScreenshotToCodex(context: Context, webView: WebView): String? = runCatching {
    val bmp = Bitmap.createBitmap(webView.width, webView.height, Bitmap.Config.ARGB_8888)
    webView.draw(AndroidCanvas(bmp))
    val app = context.applicationContext
    val paths = RuntimePaths(
        filesDir = app.filesDir,
        nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
        systemOverride = RuntimePreferences.get(app).selectedSystem,
    )
    val layout = paths.layout()
    val attachDir = File(layout.hostCodexHome, "attachments").apply { mkdirs() }
    val outFile = File(attachDir, "browser-annotate-${System.currentTimeMillis()}.png")
    FileOutputStream(outFile).use { fos ->
        bmp.compress(Bitmap.CompressFormat.PNG, 92, fos)
    }
    bmp.recycle()
    layout.hostToGuest(outFile)
}.getOrNull()

private fun normalizeUrl(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return "http://127.0.0.1:3000"
    if (clean.startsWith("http://") || clean.startsWith("https://") || clean.startsWith("file://")) return clean
    return if (clean.startsWith("127.0.0.1") || clean.startsWith("localhost")) "http://$clean"
    else "https://$clean"
}

private fun probeActiveLocalPorts(): List<Int> {
    val candidates = listOf(3000, 5173, 8000, 8080, 4173, 4200, 8888, 5000)
    return candidates.filter { port ->
        runCatching {
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", port), 120)
            }
            true
        }.getOrDefault(false)
    }
}

private fun scanWorkspaceHtmlFiles(context: Context, activeCwd: String?): List<Pair<String, String>> = runCatching {
    val cleanCwd = activeCwd?.trim().orEmpty()
    if (cleanCwd.isEmpty()) return@runCatching emptyList()
    val app = context.applicationContext
    val paths = RuntimePaths(
        filesDir = app.filesDir,
        nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
        systemOverride = RuntimePreferences.get(app).selectedSystem,
    )
    val hostDir = paths.layout().guestToHost(cleanCwd)?.takeIf { it.isDirectory }
        ?: File(cleanCwd).takeIf { it.isDirectory }
        ?: return@runCatching emptyList()
    val skipDirs = setOf("node_modules", ".git", "build", "dist", ".gradle", ".next", "__pycache__")
    hostDir.walkTopDown()
        .maxDepth(2)
        .onEnter { dir -> dir == hostDir || dir.name !in skipDirs }
        .filter { it.isFile && (it.name.endsWith(".html", ignoreCase = true) || it.name.endsWith(".htm", ignoreCase = true)) }
        .sortedByDescending { it.lastModified() }
        .take(8)
        .map { file ->
            val rel = file.relativeTo(hostDir).path.ifBlank { file.name }
            rel to "file://${file.absolutePath}"
        }
        .toList()
}.getOrDefault(emptyList())

@Composable
private fun CodexPreviewLauncherOverlay(
    failedUrl: String,
    errorCode: String,
    scanning: Boolean,
    livePorts: List<Int>,
    localHtmlFiles: List<Pair<String, String>>,
    onOpenUrl: (String) -> Unit,
    onRetry: () -> Unit,
    onRescan: () -> Unit,
    onOpenTerminal: () -> Unit,
) {
    val p = LocalCodexPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(codexSquircle(14.dp))
                .background(p.surfaceWell)
                .border(0.5.dp, p.borderLight, codexSquircle(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Lucide.Globe, null, tint = p.accent, modifier = Modifier.size(22.dp))
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = tr("预览服务尚未就绪", "No Preview Server Listening"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = p.ink,
            )
            Text(
                text = "$failedUrl · $errorCode",
                style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                color = p.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(codexSquircle(10.dp))
                    .background(p.ctaBg)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Lucide.RefreshCw, null, tint = p.ctaInk, modifier = Modifier.size(13.dp))
                Text(
                    text = tr("重试连接", "Retry"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ctaInk,
                )
            }
            Row(
                modifier = Modifier
                    .clip(codexSquircle(10.dp))
                    .background(p.surfaceWell)
                    .border(0.5.dp, p.borderLight, codexSquircle(10.dp))
                    .clickable(onClick = onOpenTerminal)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Lucide.Terminal, null, tint = p.inkSecondary, modifier = Modifier.size(13.dp))
                Text(
                    text = tr("打开终端", "Terminal"),
                    style = MaterialTheme.typography.labelMedium,
                    color = p.ink,
                )
            }
            Box(
                modifier = Modifier
                    .clip(codexSquircle(10.dp))
                    .background(p.surfaceWell)
                    .border(0.5.dp, p.borderLight, codexSquircle(10.dp))
                    .clickable(onClick = onRescan)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = if (scanning) tr("扫描中…", "Scanning…") else tr("重新扫描", "Rescan"),
                    style = MaterialTheme.typography.labelMedium,
                    color = p.inkSecondary,
                )
            }
        }

        if (livePorts.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(codexSquircle(14.dp))
                    .background(p.surface)
                    .border(0.5.dp, p.borderLight, codexSquircle(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tr("检测到的本地运行服务", "Detected Local Dev Servers"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                )
                livePorts.forEach { port ->
                    val target = "http://127.0.0.1:$port"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(10.dp))
                            .background(p.surfaceWell)
                            .clickable { onOpenUrl(target) }
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(p.success))
                        Text(
                            text = target,
                            style = CodexTabularMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            color = p.ink,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = tr("打开", "Open"),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = p.accent,
                        )
                    }
                }
            }
        }

        if (localHtmlFiles.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(codexSquircle(14.dp))
                    .background(p.surface)
                    .border(0.5.dp, p.borderLight, codexSquircle(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tr("工作区本地 HTML 页面（一键预览）", "Workspace HTML Files (1-Tap Preview)"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                )
                localHtmlFiles.forEach { (relPath, fileUrl) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(10.dp))
                            .background(p.surfaceWell)
                            .clickable { onOpenUrl(fileUrl) }
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(14.dp))
                        Text(
                            text = relPath,
                            style = CodexTabularMonoStyle.copy(fontSize = 12.sp),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = tr("预览", "Preview"),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = p.accent,
                        )
                    }
                }
            }
        }
    }
}
