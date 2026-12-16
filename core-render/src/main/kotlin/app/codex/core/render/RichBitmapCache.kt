package app.codex.core.render

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.codex.core.i18n.tr
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.X

/**
 * Process-wide bounded byte-budgeted LRU cache for rasterized Mermaid, MathJax, SVG,
 * and decoded transcript bitmaps.
 *
 * Keeps scroll-back of rich media on Frame 0 (zero flicker / zero height jump) while
 * capping total memory at 16 MiB and clearing cleanly under [CodexMemoryTrimmer].
 */
object RichBitmapCache {
    private const val MAX_BYTES = 16 * 1024 * 1024 // 16 MiB

    private val cache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.allocationByteCount.coerceAtLeast(1024)
    }

    fun get(key: String): Bitmap? {
        val bmp = cache.get(key)
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    fun put(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled && bitmap.allocationByteCount <= MAX_BYTES / 2) {
            cache.put(key, bitmap)
        }
    }

    fun clear() {
        cache.evictAll()
    }
}

/**
 * Full-screen interactive zoom/pan Lightbox for Mermaid diagrams, SVGs, Display Math equations,
 * and embedded images. Supports pinch-to-zoom (1x–5x), drag pan, double-tap zoom/reset,
 * and instant dark/light canvas contrast toggle.
 */
@Composable
fun RichMediaLightboxDialog(
    title: String,
    bitmap: Bitmap,
    initialDarkCanvas: Boolean,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var darkCanvas by remember(initialDarkCanvas) { mutableStateOf(initialDarkCanvas) }

    val canvasBg = if (darkCanvas) Color(0xFF0E1117) else Color(0xFFFDFDFE)
    val chromeBg = Color(0xCC11141B)
    val chromeFg = Color(0xFFF3F6FA)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(canvasBg),
        ) {
            // Zoomable & pannable image surface
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.15f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.4f
                                }
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = nextScale
                            offset = if (nextScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                Offset(offset.x + pan.x, offset.y + pan.y)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
            }

            // Floating top toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(chromeBg)
                        .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        color = chromeFg,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (scale > 1.05f) {
                        Text(
                            text = " · ${"%.1f".format(scale)}x",
                            color = chromeFg.copy(alpha = 0.72f),
                            fontSize = 11.5.sp,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (scale > 1.05f || offset != Offset.Zero) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(chromeBg)
                            .clickable {
                                scale = 1f
                                offset = Offset.Zero
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.RotateCcw, tr("重置缩放", "Reset zoom"), tint = chromeFg, modifier = Modifier.size(16.dp))
                    }
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(chromeBg)
                        .clickable { darkCanvas = !darkCanvas },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (darkCanvas) Lucide.Sun else Lucide.Moon,
                        contentDescription = tr("切换背景明暗", "Toggle canvas theme"),
                        tint = chromeFg,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(chromeBg)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.X, tr("关闭预览", "Close"), tint = chromeFg, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
