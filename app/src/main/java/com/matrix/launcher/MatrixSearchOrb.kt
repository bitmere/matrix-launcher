package com.matrix.launcher

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlin.math.PI
import kotlin.math.sin

private val POSTER_PROGRESS_REGEX = Regex("""\((\d+/\d+)""")

/** Maps raw backend/MCP progress messages into calm, human-friendly living-room TV copy. */
internal fun friendlySearchStatus(raw: String, isAi: Boolean, fallbackProvider: String = ""): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return if (isAi) "Thinking…" else "Searching ${fallbackProvider.ifBlank { "catalog" }}…"
    val lower = clean.lowercase()
    if (!isAi) {
        return when {
            lower.contains("cinemeta") -> "Searching catalog…"
            lower.contains("tmdb") -> "Searching TMDB…"
            lower.contains("simkl") -> "Searching SIMKL…"
            else -> clean
        }
    }
    POSTER_PROGRESS_REGEX.find(clean)?.let { match ->
        if (lower.contains("poster")) return "Loading artwork… (${match.groupValues[1]})"
    }
    return when {
        lower.contains("resolving posters") -> "Gathering artwork…"
        lower.contains("stream availability") -> "Checking where to stream…"
        lower.contains("tv platform context") -> "Checking your TV apps…"
        lower.contains("searched live web") || lower.contains("searching live web") ||
            lower.contains("researching live details") -> "Searching the web…"
        lower.contains("streaming picks") || lower.contains("drafting recommendations") -> "Curating picks for you…"
        lower.contains("reasoning") -> "Thinking…"
        lower.contains("executing") && lower.contains("tool") -> "Checking live details…"
        lower.contains("live facts retrieved") || lower.contains("found ") && lower.contains("web facts") ||
            lower.contains("generating recommendations") -> "Curating picks for you…"
        lower.contains("consulting") || lower.contains("invoking tool") -> "Thinking…"
        else -> clean.replace("in-app MCP", "").replace("  ", " ").trim()
    }
}

/** Progress stage (0..3) for AI Discovery orb dots: Thinking, Researching, Curating, Artwork. */
internal fun searchStageIndex(raw: String): Int {
    val lower = raw.lowercase()
    return when {
        lower.contains("poster") || lower.contains("artwork") -> 3
        lower.contains("live facts") || lower.contains("web facts") || lower.contains("generating") ||
            lower.contains("curating") || lower.contains("streaming picks") ||
            lower.contains("drafting") -> 2
        lower.contains("tool") || lower.contains("web") || lower.contains("stream") ||
            lower.contains("platform context") || lower.contains("live details") ||
            lower.contains("catalog checked") -> 1
        else -> 0
    }
}

/** Formats a live activity line for the streaming ticker while keeping queries, titles, and counts intact. */
internal fun formatStreamStep(raw: String): String =
    raw.trim()
        .replace("in-app MCP tool(s) in parallel", "tools in parallel")
        .replace("in-app MCP tools", "live tools")
        .replace("in-app MCP", "live tools")
        .replace("  ", " ")
        .trim()

/** Maps a stream step to a bucket key so counter updates replace the active line in-place. */
internal fun streamStepKey(raw: String): String? {
    val lower = raw.lowercase()
    return when {
        lower.startsWith("resolving posters (") -> "posters"
        lower.startsWith("streaming picks") -> "streaming-picks"
        lower.startsWith("drafting recommendations") -> "drafting"
        lower.startsWith("reasoning with ") -> "reasoning"
        else -> null
    }
}

/** Appends a live step or updates the last matching counter step in-place, bounded for TV memory. */
internal fun appendStreamStep(steps: MutableList<String>, raw: String, maxEntries: Int = 24) {
    val clean = raw.trim()
    if (clean.isEmpty()) return
    val key = streamStepKey(clean)
    if (key != null && steps.isNotEmpty() && streamStepKey(steps.last()) == key) {
        steps[steps.lastIndex] = clean
        return
    }
    if (steps.lastOrNull() == clean) return
    steps.add(clean)
    while (steps.size > maxEntries) steps.removeAt(0)
}

/** Stage energy multiplier so the Siri orb flows faster as discovery moves from thinking to curating. */
internal fun orbEnergyForStage(stage: Int): Float = when (stage) {
    1 -> 1.24f
    2 -> 1.40f
    3 -> 1.15f
    else -> 1.0f
}

/**
 * Centered AI / Search status stage featuring the borderless Gemini 4-Color Flowing Aurora Ribbon.
 * Shows the live flowing ribbon, calm stage headline, 4-stage indicator, and a sleek translucent
 * streaming activity feed so MCP searches, web queries, reasoning/token streaming, and poster
 * resolution are all visibly transparent as they happen.
 */
@Composable
internal fun MatrixSearchOrbStage(
    progress: String,
    provider: MatrixSearchProvider,
    aiModel: String,
    aiProviderLabel: String,
    query: String = "",
    steps: List<String> = emptyList(),
) {
    val isAi = provider == MatrixSearchProvider.AI
    val statusText = remember(progress, isAi, provider.title) {
        friendlySearchStatus(progress, isAi, provider.title)
    }
    val stage = remember(progress, isAi) {
        if (isAi) searchStageIndex(progress) else 0
    }
    val colors = MaterialTheme.colorScheme
    val tone = searchCardTone()
    val foreground = Color(tone.foreground)
    val muted = foreground.copy(alpha = 0.68f)
    val pillRim = remember {
        Brush.linearGradient(
            0f to Color(0x78F4F9FF),
            0.38f to Color(0x16FFFFFF),
            0.70f to Color(0x2CBD99FE),
            1f to Color(0x463186FF),
        )
    }
    val activeDotBrush = remember {
        Brush.horizontalGradient(
            0f to Color(0xFF3186FF),
            1f to Color(0xFF00B95C),
        )
    }
    val pillFill = Color(GlassContrast.over(colors.onSurface.toArgb(), 0.08, tone.fill))
    val eyebrow = stringResource(
        if (isAi) R.string.search_progress_ai_discovery else R.string.search_progress_searching
    ).uppercase()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MatrixLiquidSiriOrb(
                width = if (isAi) 360.dp else 240.dp,
                height = if (isAi) 116.dp else 78.dp,
                isAi = isAi,
                stage = stage,
            )

            // Frosted hairline capsule eyebrow pill.
            Box(
                modifier = Modifier
                    .background(pillFill, RoundedCornerShape(50))
                    .border(0.6.dp, pillRim, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = eyebrow,
                    style = MaterialTheme.typography.labelSmall,
                    color = foreground.copy(alpha = 0.90f),
                    maxLines = 1,
                )
            }

            val statusMotion = LocalMatrixCapabilities.current.transitions
            AnimatedContent(
                targetState = statusText,
                transitionSpec = {
                    if (statusMotion) {
                        (fadeIn(tween(220)) + slideInVertically(tween(220)) { h -> h / 3 })
                            .togetherWith(fadeOut(tween(110)))
                    } else {
                        androidx.compose.animation.EnterTransition.None
                            .togetherWith(androidx.compose.animation.ExitTransition.None)
                    }
                },
                label = "orbStatusHeadline",
            ) { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.headlineSmall,
                    color = foreground,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isAi) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(4) { index ->
                        val active = index == stage
                        val completed = index < stage
                        val dotModifier = Modifier
                            .height(6.dp)
                            .width(if (active) 24.dp else 6.dp)
                        Box(
                            modifier = if (active) {
                                dotModifier.background(activeDotBrush, CircleShape)
                            } else {
                                dotModifier.background(
                                    if (completed) foreground.copy(alpha = 0.72f) else foreground.copy(alpha = 0.20f),
                                    CircleShape,
                                )
                            }
                        )
                    }
                }
            }

            val caption = when {
                isAi && query.isNotBlank() -> "\"${query.trim().take(48)}\" · $aiModel"
                isAi -> "$aiModel · $aiProviderLabel"
                query.isNotBlank() -> "\"${query.trim().take(48)}\""
                else -> provider.title
            }
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // Live Liquid Glass streaming activity ticker (shows real MCP tools, web queries,
            // reasoning/draft streaming counts, and incremental poster resolution).
            if (steps.size > 1 || (steps.size == 1 && !isAi)) {
                val visibleSteps = steps.takeLast(4)
                val tickerShape = MatrixCardDefaults.artworkShape
                val tickerFill = Color(GlassContrast.over(colors.onSurface.toArgb(), 0.06, tone.fill))
                    .copy(alpha = 0.92f)
                val tickerRim = remember {
                    Brush.linearGradient(
                        0f to Color(0x46F4F9FF),
                        0.38f to Color(0x10FFFFFF),
                        1f to Color(0x2C3186FF),
                    )
                }
                Column(
                    modifier = Modifier
                        .widthIn(min = 320.dp, max = 660.dp)
                        .fillMaxWidth(0.72f)
                        .padding(top = 2.dp)
                        .background(tickerFill, tickerShape)
                        .border(0.6.dp, tickerRim, tickerShape)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    visibleSteps.forEachIndexed { index, rawStep ->
                        val isLatest = index == visibleSteps.lastIndex
                        val display = formatStreamStep(rawStep).removePrefix("✓ ").trim()
                        val markedDone = !isLatest || rawStep.trim().startsWith("✓ ")
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (markedDone) "✓" else "●",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLatest) Color(0xFF3186FF) else foreground.copy(alpha = 0.56f),
                            )
                            Text(
                                text = display,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isLatest) foreground.copy(alpha = 0.94f) else foreground.copy(alpha = 0.62f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Borderless Gemini 4-Color Flowing Aurora Ribbon for AI Discovery & Search.
 * Uses Google's 2025/2026 Gemini spark palette (#3186FF, #BD99FE, #FC413D, #FFE432, #00B95C)
 * swept across four counter-phased volumetric silk curtains, soft atmospheric bloom, and a
 * gentle luminous spine — zero circular rim or hard clipping boundary.
 *
 * Uses a real GPU AGSL RuntimeShader directly in Compose on API 33+ (zero readback or
 * saveLayer) and falls back cleanly to hoisted-Path BlendMode.Screen aurora ribbons on API 26–32
 * or on drivers that reject shader compilation.
 */
@Composable
internal fun MatrixLiquidSiriOrb(
    width: Dp,
    height: Dp,
    isAi: Boolean,
    stage: Int = 0,
    modifier: Modifier = Modifier,
) {
    val animated = LocalMatrixCapabilities.current.transitions
    val timeState = if (animated) {
        val transition = rememberInfiniteTransition(label = "geminiAuroraTime")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (PI * 2.0 * 4.0).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isAi) 24000 else 18000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "auroraTime",
        )
    } else remember { mutableFloatStateOf(2.6f) }

    val energyState = animateFloatAsState(
        targetValue = if (isAi) orbEnergyForStage(stage) else 0.85f,
        animationSpec = if (animated) tween(durationMillis = 480, easing = FastOutSlowInEasing) else snap(),
        label = "auroraEnergy",
    )

    val breatheState = if (animated) {
        val transition = rememberInfiniteTransition(label = "geminiAuroraBreathe")
        transition.animateFloat(
            initialValue = 0.985f,
            targetValue = 1.022f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "auroraBreathe",
        )
    } else remember { mutableFloatStateOf(1f) }

    val agslHandle = remember {
        if (Build.VERSION.SDK_INT >= 33) GeminiAuroraAgslHandle.createOrNull() else null
    }

    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .graphicsLayer {
                val s = breatheState.value
                scaleX = s
                scaleY = s
            }
            .drawWithCache {
                val canvasWidth = this.size.width
                val canvasHeight = this.size.height
                val fallbackResources = rememberFallbackAuroraBrushes(canvasWidth, canvasHeight, isAi)

                onDrawBehind {
                    val t = timeState.value
                    val energy = energyState.value
                    val renderedWithAgsl = if (Build.VERSION.SDK_INT >= 33 && agslHandle != null) {
                        agslHandle.draw(
                            drawScope = this,
                            width = canvasWidth,
                            height = canvasHeight,
                            time = t,
                            energy = energy,
                            isAi = if (isAi) 1f else 0f,
                        )
                    } else false

                    if (!renderedWithAgsl) {
                        drawAuroraRibbonFallback(
                            width = canvasWidth,
                            height = canvasHeight,
                            time = t,
                            energy = energy,
                            isAi = isAi,
                            brushes = fallbackResources,
                        )
                    }
                }
            },
    )
}

@RequiresApi(33)
private class GeminiAuroraAgslHandle(private val shader: RuntimeShader) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = this@GeminiAuroraAgslHandle.shader }

    fun draw(drawScope: DrawScope, width: Float, height: Float, time: Float, energy: Float, isAi: Float): Boolean {
        return try {
            shader.setFloatUniform("resolution", width, height)
            shader.setFloatUniform("time", time)
            shader.setFloatUniform("energy", energy)
            shader.setFloatUniform("isAi", isAi)
            drawScope.drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, width, height, paint)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        fun createOrNull(): GeminiAuroraAgslHandle? = runCatching {
            GeminiAuroraAgslHandle(RuntimeShader(GEMINI_AURORA_AGSL))
        }.getOrNull()
    }
}

/**
 * Pure procedural AGSL shader for the borderless Gemini 4-Color Flowing Aurora Ribbon.
 * Sweeps #3186FF (Blue Glow) -> #BD99FE (Gradient Lilac) -> #FC413D (Red Glow) ->
 * #FFE432 (Yellow Glow) -> #00B95C (Green Glow) across the bright visible core using
 * screen-like hue-preserving blending so complementary hues stay vivid without clipping.
 * Standard catalog search softly blends toward a calmer blue-lilac gradient.
 * Output is premultiplied alpha for clean compositing over any TV wallpaper or surface.
 */
private const val GEMINI_AURORA_AGSL = """
    uniform float2 resolution;
    uniform float time;
    uniform float energy;
    uniform float isAi;

    float3 sampleGeminiRamp(float xNorm, float drift, float ai) {
        // Verified Google Gemini 2025/2026 SVG palette stops.
        float3 g0 = float3(0.1922, 0.5255, 1.0000); // #3186FF Blue Glow
        float3 g1 = float3(0.7412, 0.6000, 0.9961); // #BD99FE Gradient Lilac
        float3 g2 = float3(0.9882, 0.2549, 0.2392); // #FC413D Red Glow
        float3 g3 = float3(1.0000, 0.8941, 0.1961); // #FFE432 Yellow Glow
        float3 g4 = float3(0.0000, 0.7255, 0.3608); // #00B95C Green Glow

        // Calmer blue-periwinkle-lilac stops for non-AI catalog search.
        float3 c0 = float3(0.1922, 0.5255, 1.0000); // #3186FF
        float3 c1 = float3(0.2824, 0.5765, 0.9882); // #4893FC
        float3 c2 = float3(0.4549, 0.6078, 1.0000); // #749BFF
        float3 c3 = float3(0.5882, 0.6157, 1.0000); // #969DFF
        float3 c4 = float3(0.7412, 0.6000, 0.9961); // #BD99FE

        float3 p0 = mix(c0, g0, ai);
        float3 p1 = mix(c1, g1, ai);
        float3 p2 = mix(c2, g2, ai);
        float3 p3 = mix(c3, g3, ai);
        float3 p4 = mix(c4, g4, ai);

        float s = clamp(xNorm * 0.78 + 0.5 + drift, 0.0, 1.0);
        if (s < 0.25) return mix(p0, p1, smoothstep(0.0, 1.0, s / 0.25));
        if (s < 0.50) return mix(p1, p2, smoothstep(0.0, 1.0, (s - 0.25) / 0.25));
        if (s < 0.75) return mix(p2, p3, smoothstep(0.0, 1.0, (s - 0.50) / 0.25));
        return mix(p3, p4, smoothstep(0.0, 1.0, (s - 0.75) / 0.25));
    }

    float voiceEnergy(float t, float seed) {
        float a = 0.5 + 0.5 * sin(t * 2.1 + seed);
        float b = 0.5 + 0.5 * sin(t * 3.47 + seed * 1.9);
        float c = 0.5 + 0.5 * cos(t * 1.33 - seed * 0.7);
        return 0.52 + 0.48 * (0.45 * a + 0.35 * b + 0.20 * c);
    }

    half4 main(float2 fragCoord) {
        float2 res = max(resolution, float2(1.0, 1.0));
        float2 uv = (fragCoord - 0.5 * res) / (0.5 * res.y);
        float t = time;
        float ai = clamp(isAi, 0.0, 1.0);
        float e = clamp(energy, 0.7, 1.6);

        // Normalize horizontally across the full aspect ratio so both ends feather cleanly.
        float halfSpan = max(0.5 * (res.x / res.y) * 0.84, 1.2);
        float xNorm = uv.x / halfSpan;
        float edgeFade = smoothstep(1.02, 0.16, abs(xNorm));
        float absX = min(abs(xNorm), 1.0);
        float spindle = pow(max(1.0 - absX * absX, 0.0001), 1.08);

        float sweepDrift = sin(t * 0.38) * 0.08;
        float3 sweepCol = sampleGeminiRamp(xNorm, sweepDrift, ai);

        float3 col = float3(0.0);
        float alphaAcc = 0.0;

        // Soft atmospheric bloom underneath the flowing curtain (zero hard boundary).
        float yBreath = uv.y - sin(uv.x * 0.95 - t * 0.85) * 0.10;
        float atmos = exp(-(uv.x * uv.x * (0.95 / (halfSpan * halfSpan)) + yBreath * yBreath * 2.8)) * edgeFade;
        col += sweepCol * atmos * (0.42 + 0.06 * e);
        alphaAcc += atmos * 0.38;

        // Four broad counter-phased silky aurora curtains drifting like liquid light.
        for (int i = 0; i < 4; i++) {
            float fi = float(i);
            float env = voiceEnergy(t * (0.85 + fi * 0.06) * (0.88 + 0.12 * e), fi * 1.8);
            float dir = (i == 1 || i == 2) ? -1.0 : 1.0;
            float phase = uv.x * (1.05 + fi * 0.28) + t * (1.05 + fi * 0.18) * dir;
            float yCurve = sin(phase + fi * 1.35) * (0.14 + 0.08 * env) * spindle
                         + cos(uv.x * 0.65 - t * 0.6 + fi * 2.1) * 0.07 * spindle;

            float dy = uv.y - yCurve;
            float thickness = 0.20 + 0.08 * env + 0.05 * sin(uv.x * 1.7 + t * 0.9 + fi);
            float band = exp(-(dy * dy) / max(thickness * thickness, 0.01)) * spindle;

            float rim = exp(-abs(dy) * 16.0) * spindle * (0.36 + 0.16 * env);
            float3 bandHue = sampleGeminiRamp(xNorm + (fi - 1.5) * 0.12, sweepDrift, ai);
            float3 highlightHue = mix(bandHue, float3(1.0), 0.18);

            float wBand = band * 0.56 * edgeFade;
            float wRim = rim * 0.62 * edgeFade;
            float3 layer = clamp(bandHue * wBand + highlightHue * wRim * 0.50, 0.0, 0.94);
            col = 1.0 - (1.0 - col) * (1.0 - layer);
            alphaAcc += (band * 0.44 + rim * 0.34) * edgeFade;
        }

        // Delicate specular silk spine weaving along the center of the aurora.
        float spineY = sin(uv.x * 1.35 - t * 1.25) * 0.07 * spindle
                     + cos(uv.x * 2.2 + t * 0.9) * 0.03 * spindle;
        float spineLine = exp(-abs(uv.y - spineY) * 28.0) * spindle * edgeFade * 0.50;
        float3 spineTint = mix(sweepCol, float3(1.0), 0.40) * spineLine;
        col = 1.0 - (1.0 - col) * (1.0 - spineTint);

        float outAlpha = clamp(alphaAcc + spineLine * 0.44, 0.0, 1.0);
        outAlpha *= smoothstep(1.0, 0.58, abs(uv.y));
        float3 premul = clamp(col, 0.0, 1.0) * outAlpha;
        return half4(half3(premul), half(outAlpha));
    }
"""

private class FallbackAuroraBrushes(
    val atmos: Brush,
    val ribbonBrush: Brush,
    val spineBrush: Brush,
    val ribbonPath: Path,
    val spinePath: Path,
)

private fun rememberFallbackAuroraBrushes(width: Float, height: Float, isAi: Boolean): FallbackAuroraBrushes {
    val center = Offset(width * 0.5f, height * 0.5f)
    val atmos = Brush.radialGradient(
        0f to if (isAi) Color(0x48BD99FE) else Color(0x424893FC),
        0.48f to if (isAi) Color(0x283186FF) else Color(0x22749BFF),
        1f to Color.Transparent,
        center = center,
        radius = width * 0.5f,
    )
    val ribbonBrush = if (isAi) {
        Brush.horizontalGradient(
            0f to Color.Transparent,
            0.14f to Color(0xCC3186FF),
            0.34f to Color(0xDCBD99FE),
            0.52f to Color(0xECFC413D),
            0.70f to Color(0xE8FFE432),
            0.88f to Color(0xCC00B95C),
            1f to Color.Transparent,
            startX = 0f,
            endX = width,
        )
    } else {
        Brush.horizontalGradient(
            0f to Color.Transparent,
            0.18f to Color(0xBC3186FF),
            0.42f to Color(0xD44893FC),
            0.66f to Color(0xD4969DFF),
            0.86f to Color(0xBCBD99FE),
            1f to Color.Transparent,
            startX = 0f,
            endX = width,
        )
    }
    val spineBrush = if (isAi) {
        Brush.horizontalGradient(
            0f to Color.Transparent,
            0.18f to Color(0xCC8CC2FF),
            0.42f to Color(0xE6FFD2DC),
            0.66f to Color(0xE6FFF4A0),
            0.86f to Color(0xCC7BE0AE),
            1f to Color.Transparent,
            startX = 0f,
            endX = width,
        )
    } else {
        Brush.horizontalGradient(
            0f to Color.Transparent,
            0.22f to Color(0xCC8CC2FF),
            0.55f to Color(0xE0E4E8FF),
            0.82f to Color(0xCCD8C4FF),
            1f to Color.Transparent,
            startX = 0f,
            endX = width,
        )
    }
    return FallbackAuroraBrushes(atmos, ribbonBrush, spineBrush, Path(), Path())
}

/** Pure Canvas fallback for API 26–32: borderless layered Gemini aurora ribbons using Screen blend. */
private fun DrawScope.drawAuroraRibbonFallback(
    width: Float,
    height: Float,
    time: Float,
    energy: Float,
    isAi: Boolean,
    brushes: FallbackAuroraBrushes,
) {
    val midY = height * 0.5f
    drawOval(
        brush = brushes.atmos,
        topLeft = Offset(0f, height * 0.08f),
        size = Size(width, height * 0.84f),
    )

    val ribbonPath = brushes.ribbonPath
    val segments = 28
    for (i in 0 until 4) {
        val fi = i.toFloat()
        val dir = if (i == 1 || i == 2) -1f else 1f
        val amp = height * (0.11f + (i % 2) * 0.035f) * (0.88f + 0.12f * energy)
        val halfThick = height * (0.17f - i * 0.018f)
        val phase = time * (1.05f + fi * 0.18f) * dir + fi * 1.35f

        ribbonPath.reset()
        for (s in 0..segments) {
            val frac = s.toFloat() / segments
            val u = frac * 2f - 1f
            val env = (1f - u * u).coerceAtLeast(0f)
            val yCenter = midY + sin(u * 3.1f + phase) * amp * env
            val y = yCenter - halfThick * env
            val x = frac * width
            if (s == 0) ribbonPath.moveTo(x, y) else ribbonPath.lineTo(x, y)
        }
        for (s in segments downTo 0) {
            val frac = s.toFloat() / segments
            val u = frac * 2f - 1f
            val env = (1f - u * u).coerceAtLeast(0f)
            val yCenter = midY + sin(u * 3.1f + phase) * amp * env
            val y = yCenter + halfThick * env
            ribbonPath.lineTo(frac * width, y)
        }
        ribbonPath.close()

        drawPath(
            path = ribbonPath,
            brush = brushes.ribbonBrush,
            alpha = if (isAi) (0.42f - i * 0.04f) else (0.34f - i * 0.03f),
            blendMode = BlendMode.Screen,
        )
    }

    val spinePath = brushes.spinePath
    spinePath.reset()
    for (s in 0..segments) {
        val frac = s.toFloat() / segments
        val u = frac * 2f - 1f
        val env = (1f - u * u).coerceAtLeast(0f)
        val y = midY + sin(u * 3.6f - time * 1.25f) * height * 0.06f * env
        val x = frac * width
        if (s == 0) spinePath.moveTo(x, y) else spinePath.lineTo(x, y)
    }
    drawPath(
        path = spinePath,
        brush = brushes.spineBrush,
        alpha = if (isAi) 0.72f else 0.58f,
        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
        blendMode = BlendMode.Screen,
    )
}
