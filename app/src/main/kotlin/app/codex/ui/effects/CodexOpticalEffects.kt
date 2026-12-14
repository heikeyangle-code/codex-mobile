package app.codex.ui.effects

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
import app.codex.ui.theme.LocalCodexPalette
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass

private const val SPECULAR_RIM_AGSL = """
uniform float2 size;
uniform float4 topColor;
uniform float4 edgeColor;
uniform float4 bottomColor;

half4 main(float2 coord) {
    float y = clamp(coord.y / max(size.y, 1.0), 0.0, 1.0);
    float xCenter = 1.0 - abs((coord.x / max(size.x, 1.0)) * 2.0 - 1.0);
    float specular = smoothstep(0.0, 0.35, 1.0 - y) * (0.65 + 0.35 * xCenter);
    half4 base = mix(half4(edgeColor), half4(bottomColor), smoothstep(0.5, 1.0, y));
    return mix(base, half4(topColor), specular);
}
"""

private const val CODEX_SHIMMER_AGSL = """
uniform float2 size;
uniform float progress;
uniform float4 baseColor;
uniform float4 peakColor;
uniform shader content;

half4 main(float2 coord) {
    half4 px = content.eval(coord);
    if (px.a <= 0.001) return px;
    float u = (coord.x - coord.y * 0.404) / max(min(size.x, 960.0), 1.0);
    float center = mix(-0.30, 1.30, progress);
    float beam = exp(-pow((u - center) / 0.12, 2.0));
    half3 rgb = mix(half3(baseColor.rgb), half3(peakColor.rgb), beam);
    float alpha = mix(baseColor.a, peakColor.a, beam) * px.a;
    return half4(rgb * alpha, alpha);
}
"""

/** Continuous-curvature superellipse corner shape matching Codex Desktop & Android 17. */
fun codexSquircle(radius: Dp): Shape = ContinuousRoundedCornerShape(radius)

/**
 * Dual-track Material 3 1.5 Expressive motion scheme selector:
 * - Standard: calm, crisp spring physics for structural navigation, drawers, accordions.
 * - Expressive: restrained micro-bounce strictly reserved for key focus moments
 *   (approval callout, thumb command dock expansion, slider detent).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
object CodexMotion {
    val standard: MotionScheme = MotionScheme.standard()
    val expressive: MotionScheme = MotionScheme.expressive()
}

/**
 * Codex Liquid Glass container powered by Haze 2.2 (`hazeGlass`) with automatic 4-tier degradation:
 * - Tier S: `HazePerformanceMode.Quality` live refractive glass + 1px AGSL specular rim.
 * - Tier A: `HazePerformanceMode.Balanced` downsampled glass + AGSL specular rim.
 * - Tier B: `HazePerformanceMode.Performance` hardware blur + hairline gradient rim.
 * - Tier C (Reduce Blur / opaque theme / low-RAM / thermal / API < 31): zero-blur solid charcoal/white.
 */
fun Modifier.codexGlassSurface(
    hazeState: HazeState?,
    capabilities: CodexVisualCapabilities,
    radius: Dp,
    tintColor: Color,
    opaqueFallbackColor: Color,
    isDark: Boolean,
    showSpecularRim: Boolean = true,
): Modifier = composed {
    val shape = remember(radius) { ContinuousRoundedCornerShape(radius) }
    val base = if (hazeState != null && capabilities.blurEnabled) {
        val perfMode = when (capabilities.tier) {
            CodexRenderTier.TierS -> HazePerformanceMode.Quality
            CodexRenderTier.TierA -> HazePerformanceMode.Balanced
            CodexRenderTier.TierB -> HazePerformanceMode.Performance
            CodexRenderTier.TierC -> HazePerformanceMode.Performance
        }
        val glassStyle = remember(shape, tintColor, opaqueFallbackColor) {
            GlassStyle.regular.then {
                shape(shape)
                tint(tintColor)
                fallbackColor(opaqueFallbackColor)
                backgroundColor(opaqueFallbackColor)
            }
        }
        this
            .clip(shape)
            .hazeGlass(
                input = HazeInput.Sources(hazeState),
                style = glassStyle,
                performanceMode = perfMode,
            )
    } else {
        this
            .clip(shape)
            .background(opaqueFallbackColor, shape)
    }

    if (showSpecularRim) {
        base.codexSpecularRim(
            shape = shape,
            isDark = isDark,
            useAgsl = capabilities.agslEnabled,
        )
    } else {
        base
    }
}

/**
 * 1px directional specular bevel highlight using single-pass AGSL `RuntimeShader` on API 33+,
 * falling back to a pre-cached vertical gradient brush on API 26-32.
 */
fun Modifier.codexSpecularRim(
    shape: Shape,
    isDark: Boolean,
    useAgsl: Boolean,
    width: Dp = 0.75.dp,
): Modifier = composed {
    val top = if (isDark) Color.White.copy(alpha = 0.16f) else Color(0xFF1A1C1F).copy(alpha = 0.10f)
    val edge = if (isDark) Color.White.copy(alpha = 0.06f) else Color(0xFF1A1C1F).copy(alpha = 0.05f)
    val bottom = if (isDark) Color.White.copy(alpha = 0.02f) else Color(0xFF1A1C1F).copy(alpha = 0.08f)

    if (useAgsl && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { runCatching { RuntimeShader(SPECULAR_RIM_AGSL) }.getOrNull() }
        if (shader != null) {
            return@composed this.drawWithCache {
                shader.setFloatUniform("size", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                shader.setFloatUniform("topColor", top.red, top.green, top.blue, top.alpha)
                shader.setFloatUniform("edgeColor", edge.red, edge.green, edge.blue, edge.alpha)
                shader.setFloatUniform("bottomColor", bottom.red, bottom.green, bottom.blue, bottom.alpha)
                val brush = ShaderBrush(shader)
                val outline = shape.createOutline(size, layoutDirection, this)
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = width.toPx())
                onDrawWithContent {
                    drawContent()
                    drawOutline(
                        outline = outline,
                        brush = brush,
                        style = stroke,
                    )
                }
            }
        }
    }
    this.border(width = width, brush = Brush.verticalGradient(listOf(top, edge, bottom)), shape = shape)
}

/**
 * Viewport-clamped 112-degree 2000ms text shimmer strictly gated by Compose 1.13
 * `onVisibilityChanged` and independent Reduce Motion / Shimmer preferences.
 * When scrolled offscreen or backgrounded, the frame clock suspends to zero GPU work.
 */
fun Modifier.codexTextShimmer(
    active: Boolean,
    capabilities: CodexVisualCapabilities,
    isDark: Boolean,
): Modifier = composed {
    if (!active || !capabilities.shimmerActive) return@composed this

    var isVisible by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isVisible, active, capabilities.shimmerActive) {
        if (!isVisible || !active || !capabilities.shimmerActive) return@LaunchedEffect
        val startMs = withFrameMillis { it }
        while (true) {
            val nowMs = withFrameMillis { it }
            progress = ((nowMs - startMs) % 2000L) / 2000f
        }
    }

    val gated = this.onVisibilityChanged(minDurationMs = 0L, minFractionVisible = 0.05f) { visible ->
        isVisible = visible
    }

    if (capabilities.agslEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { runCatching { RuntimeShader(CODEX_SHIMMER_AGSL) }.getOrNull() }
        if (shader != null) {
            val baseColor = if (isDark) Color.White.copy(alpha = 0.58f) else Color(0xFF1A1C1F).copy(alpha = 0.48f)
            val peakColor = if (isDark) Color.White.copy(alpha = 0.98f) else Color(0xFF1A1C1F).copy(alpha = 0.95f)
            return@composed gated.graphicsLayer {
                if (isVisible) {
                    shader.setFloatUniform("size", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    shader.setFloatUniform("progress", progress)
                    shader.setFloatUniform("baseColor", baseColor.red, baseColor.green, baseColor.blue, baseColor.alpha)
                    shader.setFloatUniform("peakColor", peakColor.red, peakColor.green, peakColor.blue, peakColor.alpha)
                    renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
                } else {
                    renderEffect = null
                }
            }
        }
    }

    // Tier B / C lightweight fallback: subtle alpha pulse without shader overhead.
    val pulse = if (isVisible) {
        0.62f + 0.36f * kotlin.math.sin(progress * Math.PI).toFloat().coerceIn(0f, 1f)
    } else {
        1f
    }
    gated.graphicsLayer { alpha = pulse }
}

/**
 * Draw-phase morphing status orb (`Idle Circle` <-> `Thinking 4-Star` <-> `Resting` <-> `Needs Input`).
 * Uses `androidx.graphics:graphics-shapes` Morph with zero recomposition per frame.
 */
enum class CodexOrbStatus { Idle, Thinking, Resting, NeedsInput, Error }

@Composable
fun CodexMorphStatusOrb(
    status: CodexOrbStatus,
    capabilities: CodexVisualCapabilities,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
) {
    val p = LocalCodexPalette.current
    val color = when (status) {
        CodexOrbStatus.Idle -> p.success
        CodexOrbStatus.Thinking -> p.accent
        CodexOrbStatus.Resting -> p.info
        CodexOrbStatus.NeedsInput -> p.warning
        CodexOrbStatus.Error -> p.danger
    }

    val morphProgress by animateFloatAsState(
        targetValue = when (status) {
            CodexOrbStatus.Thinking -> 1f
            CodexOrbStatus.NeedsInput -> 0.55f
            else -> 0f
        },
        animationSpec = tween(durationMillis = if (capabilities.motionReduced) 80 else 360),
        label = "orbMorph",
    )

    val rotation by if (status == CodexOrbStatus.Thinking && !capabilities.motionReduced) {
        val infinite = rememberInfiniteTransition(label = "orbSpin")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbAngle",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }

    val morph = remember {
        val circle = RoundedPolygon.circle(numVertices = 8)
        val star = RoundedPolygon.star(
            numVerticesPerRadius = 4,
            innerRadius = 0.52f,
            rounding = CornerRounding(radius = 0.22f),
        )
        Morph(start = circle, end = star)
    }
    val composePath = remember { Path() }
    val androidPath = remember { android.graphics.Path() }
    val matrix = remember { Matrix() }

    Canvas(
        modifier = modifier
            .size(size)
            .graphicsLayer { rotationZ = rotation },
    ) {
        androidPath.rewind()
        morph.toPath(progress = morphProgress, path = androidPath)
        composePath.reset()
        composePath.addPath(androidPath.asComposePath())
        matrix.reset()
        val scale = this.size.minDimension / 2.2f
        matrix.translate(this.size.width / 2f, this.size.height / 2f)
        matrix.scale(scale, scale)
        composePath.transform(matrix)
        drawPath(path = composePath, color = color)
    }
}

/**
 * Material 3 1.5 Expressive Wavy Progress indicator for long-running turns and Goal mode.
 * Remains clearly visible even when decorative shimmer is disabled.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CodexWavyProgressBar(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    color: Color = LocalCodexPalette.current.accent,
    trackColor: Color = LocalCodexPalette.current.border,
) {
    if (progress != null) {
        LinearWavyProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = modifier,
            color = color,
            trackColor = trackColor,
        )
    } else {
        LinearWavyProgressIndicator(
            modifier = modifier,
            color = color,
            trackColor = trackColor,
        )
    }
}

/**
 * Top & bottom delicate edge-fade scrim over scrolling feed so messages dissolve cleanly
 * beneath the floating 48dp Dynamic Capsule and Thumb Command Dock without muddying Haze 2.2 glass.
 */
@Composable
fun CodexFeedEdgeFade(
    isTop: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val stops = if (isTop) {
        listOf(color.copy(alpha = 0.52f), color.copy(alpha = 0.16f), Color.Transparent)
    } else {
        listOf(Color.Transparent, color.copy(alpha = 0.18f), color.copy(alpha = 0.56f))
    }
    Box(
        modifier = modifier.background(
            brush = Brush.verticalGradient(colors = stops),
            shape = RoundedCornerShape(0.dp),
        ),
    )
}

/**
 * Geometric Codex emblem (precision monochrome ring + command chevron + cursor bar)
 * rendered cleanly at any DPI without bitmap artifacts.
 */
@Composable
fun CodexLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    tint: Color = LocalCodexPalette.current.ink,
) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val stroke = (s * 0.085f).coerceAtLeast(1.8f)
        val radius = s * 0.44f
        val center = Offset(s / 2f, s / 2f)
        // Outer precision ring
        drawCircle(
            color = tint.copy(alpha = 0.22f),
            radius = radius,
            center = center,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke),
        )
        // Inner command chevron `>`
        val chev = Path().apply {
            moveTo(s * 0.34f, s * 0.35f)
            lineTo(s * 0.49f, s * 0.50f)
            lineTo(s * 0.34f, s * 0.65f)
        }
        drawPath(
            path = chev,
            color = tint,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            ),
        )
        // Terminal underscore cursor `_`
        drawLine(
            color = tint,
            start = Offset(s * 0.53f, s * 0.63f),
            end = Offset(s * 0.68f, s * 0.63f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
    }
}

