package app.codex.ui.workspace

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.codex.core.i18n.tr
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Lucide

/**
 * Captured DOM inspection target produced by Deck 2's In-App Browser Annotate Mode.
 */
data class BrowserPickedElement(
    val url: String,
    val selector: String,
    val tag: String,
    val text: String,
    val computedFontSize: String,
    val computedColor: String,
)

private val ANNOTATE_BRIDGE_JS = """
(function() {
  if (window.__codexAnnotateInstalled) return;
  window.__codexAnnotateInstalled = true;
  window.__codexAnnotateActive = false;
  var box = document.createElement('div');
  box.id = '__codex_annotate_box';
  box.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483647;border:2px solid #339CFF;background:rgba(51,156,255,0.14);border-radius:6px;display:none;';
  document.documentElement.appendChild(box);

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

  document.addEventListener('click', function(ev) {
    if (!window.__codexAnnotateActive) return;
    ev.preventDefault();
    ev.stopPropagation();
    var el = ev.target;
    if (!el || el.id === '__codex_annotate_box') return;
    var r = el.getBoundingClientRect();
    box.style.left = r.left + 'px';
    box.style.top = r.top + 'px';
    box.style.width = r.width + 'px';
    box.style.height = r.height + 'px';
    box.style.display = 'block';
    var cs = window.getComputedStyle(el);
    if (window.CodexAnnotateBridge) {
      window.CodexAnnotateBridge.onElementPicked(
        window.location.href,
        cssPath(el),
        el.tagName.toLowerCase(),
        (el.innerText || '').trim().slice(0, 120),
        cs.fontSize || '',
        cs.color || ''
      );
    }
  }, true);
})();
""".trimIndent()

/**
 * Deck 2 Lazy On-Demand In-App Browser with Annotate & Adjust visual inspection bar.
 * WebView is created ONLY when this composable enters composition (0 WebView at cold start).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CodexBrowserAnnotatePane(
    url: String,
    annotateEnabled: Boolean,
    desktopMode: Boolean,
    haptics: CodexHaptics,
    onUrlChange: (String) -> Unit,
    onToggleAnnotate: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onSendAnnotationToChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    var urlInput by remember(url) { mutableStateOf(url) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var picked by remember { mutableStateOf<BrowserPickedElement?>(null) }
    var adjustNote by remember { mutableStateOf("") }
    var targetFontSize by remember { mutableStateOf("") }
    var targetColor by remember { mutableStateOf("") }

    LaunchedEffect(annotateEnabled, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        wv.evaluateJavascript(ANNOTATE_BRIDGE_JS, null)
        wv.evaluateJavascript("window.__codexAnnotateActive = $annotateEnabled; if (!$annotateEnabled) { var b = document.getElementById('__codex_annotate_box'); if (b) b.style.display='none'; }", null)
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
        }
    }

    Column(modifier = modifier.fillMaxSize().background(p.bg)) {
        // Browser Toolbar: Back / Forward / Reload / URL / Desktop Toggle / Annotate Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceWell)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = { webViewRef?.goBack() }, modifier = Modifier.size(30.dp)) {
                Icon(Lucide.ArrowLeft, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp))
            }
            IconButton(onClick = { webViewRef?.goForward() }, modifier = Modifier.size(30.dp)) {
                Icon(Lucide.ArrowRight, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp))
            }
            IconButton(onClick = { webViewRef?.reload() }, modifier = Modifier.size(30.dp)) {
                Icon(Lucide.RefreshCw, null, tint = p.inkSecondary, modifier = Modifier.size(14.dp))
            }

            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                singleLine = true,
                textStyle = CodexTabularMonoStyle.copy(color = p.ink, fontSize = 11.5.sp),
                placeholder = { Text("http://127.0.0.1:3000", color = p.inkMuted) },
                modifier = Modifier.weight(1f),
            )

            Box(
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .background(p.surfaceRaised)
                    .clickable {
                        val dest = normalizeUrl(urlInput)
                        onUrlChange(dest)
                        webViewRef?.loadUrl(dest)
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text("Go", style = CodexTabularMonoStyle, color = p.ink)
            }

            IconButton(onClick = onToggleDesktopMode, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = if (desktopMode) Lucide.Monitor else Lucide.Smartphone,
                    contentDescription = null,
                    tint = if (desktopMode) p.accent else p.inkSecondary,
                    modifier = Modifier.size(15.dp),
                )
            }

            Box(
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .background(if (annotateEnabled) p.accentSoft else p.surfaceRaised)
                    .border(0.75.dp, if (annotateEnabled) p.accent else p.border, codexSquircle(CodexRadii.Button))
                    .clickable {
                        haptics.swipeDetent(!annotateEnabled)
                        onToggleAnnotate()
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Lucide.Crosshair,
                        null,
                        tint = if (annotateEnabled) p.accent else p.inkSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = tr("批注", "Annotate"),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                        color = if (annotateEnabled) p.accent else p.ink,
                    )
                }
            }
        }

        // Lazy WebView surface
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webChromeClient = WebChromeClient()
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onElementPicked(
                                    pageUrl: String,
                                    selector: String,
                                    tag: String,
                                    text: String,
                                    fontSize: String,
                                    color: String,
                                ) {
                                    post {
                                        haptics.loupeSnap()
                                        picked = BrowserPickedElement(
                                            url = pageUrl,
                                            selector = selector,
                                            tag = tag,
                                            text = text,
                                            computedFontSize = fontSize,
                                            computedColor = color,
                                        )
                                        targetFontSize = fontSize
                                        targetColor = color
                                    }
                                }
                            },
                            "CodexAnnotateBridge",
                        )
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                if (!loadedUrl.isNullOrBlank()) {
                                    urlInput = loadedUrl
                                    onUrlChange(loadedUrl)
                                }
                                view?.evaluateJavascript(ANNOTATE_BRIDGE_JS, null)
                                view?.evaluateJavascript("window.__codexAnnotateActive = $annotateEnabled;", null)
                            }
                        }
                        loadUrl(normalizeUrl(url))
                        webViewRef = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Adjust & Annotate Bottom Drawer when an element is picked
        AnimatedVisibility(visible = picked != null) {
            picked?.let { el ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.surfaceElevated)
                        .border(0.75.dp, p.accent.copy(alpha = 0.45f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "${el.tag} · ${el.selector}",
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
                            modifier = Modifier.size(16.dp).clickable { picked = null },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = targetFontSize,
                            onValueChange = { targetFontSize = it },
                            label = { Text(tr("字号目标", "Font size")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = targetColor,
                            onValueChange = { targetColor = it },
                            label = { Text(tr("颜色目标", "Color")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = adjustNote,
                            onValueChange = { adjustNote = it },
                            placeholder = { Text(tr("输入给 Codex 的视觉修改意见…", "Describe visual fix for Codex…"), color = p.inkMuted) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                val prompt = buildString {
                                    appendLine("[Browser Annotate Target]")
                                    appendLine("URL: ${el.url}")
                                    appendLine("Selector: `${el.selector}` (<${el.tag}>)")
                                    if (el.text.isNotBlank()) appendLine("Text: \"${el.text}\"")
                                    if (targetFontSize != el.computedFontSize) appendLine("Adjust font-size: ${el.computedFontSize} -> $targetFontSize")
                                    if (targetColor != el.computedColor) appendLine("Adjust color: ${el.computedColor} -> $targetColor")
                                    if (adjustNote.isNotBlank()) appendLine("Note: ${adjustNote.trim()}")
                                }.trim()
                                haptics.approveConfirm()
                                onSendAnnotationToChat(prompt)
                                picked = null
                                adjustNote = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                            shape = codexSquircle(CodexRadii.Button),
                        ) {
                            Icon(Lucide.Send, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr("送入对话", "Send"))
                        }
                    }
                }
            }
        }
    }
}

private fun normalizeUrl(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return "http://127.0.0.1:3000"
    if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
    return if (clean.startsWith("127.0.0.1") || clean.startsWith("localhost")) "http://$clean"
    else "https://$clean"
}
