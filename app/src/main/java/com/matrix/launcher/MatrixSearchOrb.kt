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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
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
 * Centered Liquid Glass AI / Search status stage inspired by Apple's iOS 27 Liquid Glass Siri AI Orb.
 * Shows the live volumetric orb, calm stage headline, 4-stage indicator, and a sleek translucent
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
            0.40f to Color(0x16FFFFFF),
            0.70f to Color(0x28C4A0FF),
            1f to Color(0x467CEEFF),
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
                size = if (isAi) 138.dp else 90.dp,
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

            AnimatedContent(
                targetState = statusText,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInVertically(tween(220)) { h -> h / 3 })
                        .togetherWith(fadeOut(tween(110)))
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
                        val dotColor = when {
                            active -> Color(0xFF7CEEFF)
                            completed -> foreground.copy(alpha = 0.72f)
                            else -> foreground.copy(alpha = 0.20f)
                        }
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(if (active) 24.dp else 6.dp)
                                .background(dotColor, CircleShape)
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
                val tickerShape = RoundedCornerShape(16.dp)
                val tickerFill = Color(GlassContrast.over(colors.onSurface.toArgb(), 0.06, tone.fill))
                    .copy(alpha = 0.92f)
                val tickerRim = remember {
                    Brush.linearGradient(
                        0f to Color(0x46F4F9FF),
                        0.38f to Color(0x10FFFFFF),
                        1f to Color(0x2A9EDDFF),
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
                                color = if (isLatest) Color(0xFF7CEEFF) else foreground.copy(alpha = 0.56f),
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
 * Liquid Glass Siri AI Orb modeled after iOS 27's dark glass marble with volumetric
 * spindle-tapered flowing ribbons, hot-core fusion, Snell's-law lensing, chromatic
 * Fresnel dispersion, curved studio specular crescent, and lower meniscus caustic arc.
 *
 * Uses a real GPU AGSL RuntimeShader directly in Compose on API 33+ (zero readback or
 * saveLayer) and falls back cleanly to clipped BlendMode.Screen silk ribbons on API 26–32
 * or on drivers that reject shader compilation.
 */
@Composable
internal fun MatrixLiquidSiriOrb(
    size: Dp,
    isAi: Boolean,
    stage: Int = 0,
    modifier: Modifier = Modifier,
) {
    val animated = LocalMatrixCapabilities.current.transitions
    val timeState = if (animated) {
        val transition = rememberInfiniteTransition(label = "liquidSiriOrbTime")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (PI * 2.0 * 4.0).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isAi) 24000 else 18000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbTime",
        )
    } else remember { mutableFloatStateOf(2.4f) }

    val energyState = animateFloatAsState(
        targetValue = if (isAi) orbEnergyForStage(stage) else 0.85f,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "orbEnergy",
    )

    val breatheState = if (animated) {
        val transition = rememberInfiniteTransition(label = "liquidSiriBreathe")
        transition.animateFloat(
            initialValue = 0.975f,
            targetValue = 1.028f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "orbBreathe",
        )
    } else remember { mutableFloatStateOf(1f) }

    val agslHandle = remember {
        if (Build.VERSION.SDK_INT >= 33) SiriOrbAgslHandle.createOrNull() else null
    }

    // Reserve extra room for the ambient caustic glow leaking outside the curved glass rim.
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                val s = breatheState.value
                scaleX = s
                scaleY = s
            }
            .drawWithCache {
                val orbWidth = this.size.width
                val orbHeight = this.size.height
                val center = Offset(orbWidth * 0.5f, orbHeight * 0.5f)
                val radius = this.size.minDimension * 0.36f
                val clipCircle = Path().apply {
                    addOval(
                        androidx.compose.ui.geometry.Rect(
                            left = center.x - radius,
                            top = center.y - radius,
                            right = center.x + radius,
                            bottom = center.y + radius,
                        )
                    )
                }
                val fallbackPaintResources = rememberFallbackBrushes(center, radius, isAi)

                onDrawBehind {
                    val t = timeState.value
                    val energy = energyState.value
                    val renderedWithAgsl = if (Build.VERSION.SDK_INT >= 33 && agslHandle != null) {
                        agslHandle.draw(
                            drawScope = this,
                            width = orbWidth,
                            height = orbHeight,
                            time = t,
                            energy = energy,
                            isAi = if (isAi) 1f else 0f,
                        )
                    } else false

                    if (!renderedWithAgsl) {
                        drawSilkRibbonOrbFallback(
                            center = center,
                            radius = radius,
                            clipCircle = clipCircle,
                            time = t,
                            energy = energy,
                            isAi = isAi,
                            brushes = fallbackPaintResources,
                        )
                    }
                }
            },
    )
}

@RequiresApi(33)
private class SiriOrbAgslHandle(private val shader: RuntimeShader) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = this@SiriOrbAgslHandle.shader }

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
        fun createOrNull(): SiriOrbAgslHandle? = runCatching {
            SiriOrbAgslHandle(RuntimeShader(SIRI_ORB_AGSL))
        }.getOrNull()
    }
}

/**
 * Pure procedural AGSL shader for the iOS 27 Liquid Glass Siri AI Orb.
 * Evaluates a curved dark glass sphere with Snell's law edge refraction, RGB chromatic
 * dispersion, 4 domain-warped volumetric spindle wave ribbons with hot-core fusion,
 * top-left crescent studio specular reflection, and bottom-right caustic meniscus arc.
 * Output is premultiplied alpha for clean compositing over any TV wallpaper or surface.
 */
private const val SIRI_ORB_AGSL = """
    uniform float2 resolution;
    uniform float time;
    uniform float energy;
    uniform float isAi;

    float2 rotate2d(float2 p, float a) {
        float c = cos(a);
        float s = sin(a);
        return float2(p.x * c - p.y * s, p.x * s + p.y * c);
    }

    // Evaluates 4 interwoven volumetric spindle-tapered Siri wave ribbons inside the orb.
    float3 siriWaves(float2 p, float t, float e, float ai) {
        float3 col = float3(0.0);

        float3 c0 = mix(float3(0.44, 0.80, 1.00), float3(0.06, 0.90, 1.00), ai);
        float3 c1 = mix(float3(0.56, 0.68, 0.98), float3(0.32, 0.40, 1.00), ai);
        float3 c2 = mix(float3(0.72, 0.84, 1.00), float3(0.80, 0.26, 1.00), ai);
        float3 c3 = mix(float3(0.88, 0.94, 1.00), float3(1.00, 0.40, 0.72), ai);

        float speed = t * (0.72 + 0.20 * e);

        // Domain warp gives liquid silk inertia rather than rigid sine oscillation.
        float2 wp = p;
        wp.x += sin(p.y * 2.2 + speed * 0.65) * 0.14;
        wp.y += cos(p.x * 1.9 - speed * 0.52) * 0.12;

        for (int i = 0; i < 4; i++) {
            float fi = float(i);
            float tilt = (fi - 1.5) * 0.24 + sin(speed * 0.24 + fi * 1.55) * 0.28;
            float2 q = rotate2d(wp, tilt);

            // Spindle envelope clamps ribbon amplitude cleanly at both lateral edges.
            float u = clamp(abs(q.x), 0.0, 1.0);
            float spindle = pow(max(1.0 - u * u, 0.0001), 1.45);

            float freq = 2.1 + fi * 0.48;
            float phase = speed * (0.90 + fi * 0.16) + fi * 1.65;
            float waveCenter = sin(q.x * freq + phase) * (0.24 + 0.04 * fi) * spindle
                             + cos(q.x * (freq * 1.45) - phase * 0.62) * 0.08 * spindle;

            float d = abs(q.y - waveCenter);
            float body = smoothstep(0.56, 0.0, d) * spindle;
            float ribbon = (0.048 + 0.012 * e) / (d + 0.068 + 0.016 * fi) * spindle;
            float filament = exp(-d * 14.0) * spindle * (0.42 + 0.18 * e);

            float3 tint = (i == 0) ? c0 : ((i == 1) ? c1 : ((i == 2) ? c2 : c3));
            col += tint * (ribbon * 0.36 + body * 0.38 + filament * 0.48);
        }

        // Hot-core fusion: intersecting wave crests ignite a luminous white-hot glass core.
        float r2 = dot(p, p);
        float centerBoost = exp(-r2 * 3.0);
        float density = dot(col, float3(0.32, 0.42, 0.26));
        float hotCore = pow(max(density - 0.62, 0.0001), 1.85) * (0.52 + 0.48 * centerBoost);
        col += float3(0.95, 0.98, 1.00) * hotCore * 0.78;

        // Soft inner ambient swirl so the glass marble is never empty between ribbons.
        float swirl = 0.5 + 0.5 * sin(atan(p.y, p.x) * 2.0 - speed * 0.55 + r2 * 2.2);
        float3 ambientTint = mix(c1, c0, swirl);
        col += ambientTint * exp(-r2 * 1.50) * 0.22 * e;

        return col;
    }

    half4 main(float2 fragCoord) {
        float2 center = resolution * 0.5;
        float orbRadius = min(resolution.x, resolution.y) * 0.36;
        float2 uv = (fragCoord - center) / max(orbRadius, 1.0);
        float r = length(uv);
        float ai = clamp(isAi, 0.0, 1.0);
        float e = clamp(energy, 0.7, 1.7);

        // Ambient caustic aura breathing softly around the outer sphere.
        float haloMask = exp(-max(r - 0.88, 0.0) * 4.0) * smoothstep(1.56, 0.90, r);
        float haloAngle = atan(uv.y, uv.x) - time * 0.35;
        float3 haloA = mix(float3(0.55, 0.82, 1.00), float3(0.14, 0.88, 1.00), ai);
        float3 haloB = mix(float3(0.68, 0.78, 1.00), float3(0.82, 0.32, 1.00), ai);
        float3 haloC = mix(float3(0.82, 0.90, 1.00), float3(1.00, 0.42, 0.74), ai);
        float hMix = 0.5 + 0.5 * sin(haloAngle * 2.0);
        float3 haloCol = mix(mix(haloA, haloB, hMix), haloC, 0.35 + 0.35 * sin(haloAngle + 1.8));
        float haloAlpha = haloMask * (0.26 + 0.06 * e);

        if (r >= 1.02) {
            return half4(haloCol * haloAlpha, haloAlpha);
        }

        // Hemisphere surface normal for Snell's law refraction & Fresnel optics.
        float clampedR = min(r, 0.9999);
        float z = sqrt(max(1.0 - clampedR * clampedR, 0.0));
        float3 N = float3(uv, z);

        // Curved lens refraction bending inner waves toward the glass thickness boundary.
        float bend = 1.0 - 0.28 * (1.0 - z);
        float2 refrUv = uv * bend;

        // Per-channel chromatic dispersion strongest along the grazing curved rim.
        float disp = 0.062 * pow(max(1.0 - z, 0.0001), 1.80) * (0.75 + 0.25 * ai);
        float3 wR = siriWaves(refrUv * (1.0 - disp), time, e, ai);
        float3 wG = siriWaves(refrUv, time, e, ai);
        float3 wB = siriWaves(refrUv * (1.0 + disp), time, e, ai);
        float3 plasma = float3(wR.r, wG.g, wB.b);

        // Smoked dark obsidian Liquid Glass body (matches iOS 27's glossy glass marble).
        float3 glassDeep = mix(float3(0.04, 0.055, 0.095), float3(0.025, 0.035, 0.078), ai);
        float3 glassMid = mix(float3(0.09, 0.12, 0.19), float3(0.06, 0.08, 0.16), ai);
        float3 body = mix(glassDeep, glassMid, smoothstep(0.0, 0.90, z));

        // Combine dark glass substrate with luminous volumetric ribbons (filmic roll-off).
        float3 color = body + plasma;
        color = float3(1.0) - exp(-color * 1.16);

        // Inner thickness absorption right inside the glass wall.
        float innerRimShadow = smoothstep(0.68, 0.96, r) * (1.0 - smoothstep(0.955, 1.0, r));
        color *= 1.0 - innerRimShadow * 0.34;

        // Grazing Fresnel edge glow with subtle spectral prism tint.
        float fresnel = pow(max(1.0 - z, 0.0001), 3.0);
        float rimAngle = atan(uv.y, uv.x) + time * 0.28;
        float3 prismRim = mix(
            mix(float3(0.75, 0.92, 1.00), float3(0.24, 0.94, 1.00), ai),
            mix(float3(0.92, 0.96, 1.00), float3(0.88, 0.38, 1.00), ai),
            0.5 + 0.5 * sin(rimAngle * 2.0)
        );
        color += prismRim * fresnel * 0.68;

        // Sharp directional studio specular highlight + curved upper-left meniscus crescent.
        float3 keyDir = normalize(float3(-0.54, -0.74, 0.40));
        float ndl = max(dot(N, keyDir), 0.0001);
        float specTight = pow(ndl, 42.0);
        float specBroad = pow(ndl, 8.0);
        float upperArcMask = smoothstep(0.81, 0.87, r) * smoothstep(0.94, 0.885, r);
        float upperArcDir = smoothstep(0.32, 0.90, dot(normalize(uv + 1e-4), normalize(float2(-0.58, -0.81))));
        float upperCrescent = upperArcMask * upperArcDir * 0.62;

        // Opposite lower-right prismatic caustic bounce arc (light exiting thick curved glass).
        float lowerArcMask = smoothstep(0.82, 0.905, r) * smoothstep(0.985, 0.92, r);
        float lowerArcDir = smoothstep(0.20, 0.88, dot(normalize(uv + 1e-4), normalize(float2(0.54, 0.84))));
        float lowerCaustic = lowerArcMask * lowerArcDir;
        float3 causticTint = mix(
            float3(0.72, 0.92, 1.00),
            mix(float3(0.34, 0.92, 1.00), float3(0.92, 0.48, 1.00), 0.5 + 0.5 * sin(uv.x * 2.8 - time * 0.4)),
            ai
        );

        color += float3(0.96, 0.99, 1.00) * (specTight * 0.68 + specBroad * 0.12 + upperCrescent);
        color += causticTint * lowerCaustic * 0.64;

        // Ultra-crisp hairline edge lip (0.5–1px optical rim, never a thick white border).
        float hairLip = smoothstep(0.962, 0.992, r) * smoothstep(1.004, 0.994, r);
        float topBias = 0.50 + 0.50 * max(dot(normalize(uv + 1e-4), normalize(float2(-0.55, -0.83))), 0.0);
        color += float3(0.94, 0.98, 1.00) * hairLip * (0.48 * topBias);

        // Smooth antialiased sphere coverage composited over outer ambient aura.
        float sphereAlpha = 1.0 - smoothstep(0.985, 1.008, r);
        float outAlpha = sphereAlpha + haloAlpha * (1.0 - sphereAlpha);
        float3 premul = color * sphereAlpha + haloCol * haloAlpha * (1.0 - sphereAlpha);
        return half4(half3(clamp(premul, 0.0, 1.0)), half(clamp(outAlpha, 0.0, 1.0)));
    }
"""

private class FallbackOrbBrushes(
    val halo: Brush,
    val core: Brush,
    val hotCore: Brush,
    val upperSpecular: Brush,
    val rimBrush: Brush,
    val causticArcBrush: Brush,
    val ribbonBrushes: Array<Brush>,
    val ribbonPath: Path,
)

private fun rememberFallbackBrushes(center: Offset, radius: Float, isAi: Boolean): FallbackOrbBrushes {
    val halo = Brush.radialGradient(
        0f to if (isAi) Color(0x463CE6FF) else Color(0x329AD8FF),
        0.55f to if (isAi) Color(0x22C45AFF) else Color(0x1480B8FF),
        1f to Color.Transparent,
        center = center,
        radius = radius * 1.48f,
    )
    val core = Brush.radialGradient(
        0f to Color(0xF519233B),
        0.65f to Color(0xF70C1120),
        1f to Color(0xFC070A14),
        center = Offset(center.x - radius * 0.14f, center.y - radius * 0.16f),
        radius = radius,
    )
    val hotCore = Brush.radialGradient(
        0f to Color(0x9EF5FBFF),
        0.38f to if (isAi) Color(0x5288EAFF) else Color(0x3EA6E2FF),
        1f to Color.Transparent,
        center = center,
        radius = radius * 0.56f,
    )
    val upperSpecular = Brush.linearGradient(
        0f to Color(0xDCF6FBFF),
        0.55f to Color(0x55E2F4FF),
        1f to Color.Transparent,
        start = Offset(center.x - radius, center.y - radius),
        end = Offset(center.x + radius * 0.25f, center.y + radius * 0.25f),
    )
    val rimBrush = Brush.linearGradient(
        0f to Color(0xE8F6FBFF),
        0.24f to if (isAi) Color(0xA64AEFFF) else Color(0x88A8E4FF),
        0.52f to Color(0x14FFFFFF),
        0.78f to if (isAi) Color(0xB0D874FF) else Color(0x6698D4FF),
        1f to if (isAi) Color(0xCC6CEBFF) else Color(0x88CBEBFF),
        start = Offset(center.x - radius, center.y - radius),
        end = Offset(center.x + radius, center.y + radius),
    )
    val causticArcBrush = Brush.linearGradient(
        0f to Color.Transparent,
        0.4f to if (isAi) Color(0x88B89EFF) else Color(0x66CBE8FF),
        1f to if (isAi) Color(0xB86CEBFF) else Color(0x88E2F4FF),
        start = Offset(center.x - radius * 0.2f, center.y - radius * 0.2f),
        end = Offset(center.x + radius, center.y + radius),
    )
    val tints = if (isAi) {
        arrayOf(
            Color(0xD82CEEFF),
            Color(0xCC4C6AFF),
            Color(0xC8D856FF),
            Color(0xBEFF74B2),
        )
    } else {
        arrayOf(
            Color(0xBA8CE0FF),
            Color(0x9E7AA6FF),
            Color(0x88CBE8FF),
            Color(0x78EAF6FF),
        )
    }
    val ribbonBrushes = tints.map { tint ->
        Brush.horizontalGradient(
            0f to Color.Transparent,
            0.22f to tint.copy(alpha = 0.55f),
            0.50f to tint,
            0.78f to tint.copy(alpha = 0.55f),
            1f to Color.Transparent,
            startX = center.x - radius,
            endX = center.x + radius,
        )
    }.toTypedArray()

    return FallbackOrbBrushes(halo, core, hotCore, upperSpecular, rimBrush, causticArcBrush, ribbonBrushes, Path())
}

/** Pure Canvas fallback for API 26–32: clipped flowing spindle ribbons with Screen/Plus fusion. */
private fun DrawScope.drawSilkRibbonOrbFallback(
    center: Offset,
    radius: Float,
    clipCircle: Path,
    time: Float,
    energy: Float,
    isAi: Boolean,
    brushes: FallbackOrbBrushes,
) {
    // 1. Soft breathing outer ambient aura.
    drawCircle(brushes.halo, radius = radius * 1.48f, center = center)
    // 2. Dark obsidian optical glass core.
    drawCircle(brushes.core, radius = radius, center = center)
    // 3. Clipped volumetric spindle-tapered Siri silk ribbons blended luminously.
    clipPath(clipCircle) {
        val speed = time * (0.75f + 0.20f * energy)
        val path = brushes.ribbonPath
        for (i in brushes.ribbonBrushes.indices) {
            val tiltDeg = (i * 44f) + sin(speed * 0.26f + i * 1.45f) * 24f
            val amp = radius * (0.28f + (i % 2) * 0.09f) * (0.85f + 0.15f * energy)
            val thickness = radius * (0.22f - i * 0.025f)
            val phase = speed * (0.95f + i * 0.18f) + i * 1.72f
            path.reset()
            val segments = 20
            // Upper spindle contour
            for (s in 0..segments) {
                val frac = s.toFloat() / segments
                val x = (frac * 2f - 1f) * radius
                val env = (1f - (frac * 2f - 1f) * (frac * 2f - 1f)).coerceAtLeast(0f)
                val waveY = sin(x / radius * 2.8f + phase) * amp * env
                val y = waveY - thickness * env * 0.7f
                if (s == 0) path.moveTo(center.x + x, center.y + y)
                else path.lineTo(center.x + x, center.y + y)
            }
            // Lower spindle contour (reverse)
            for (s in segments downTo 0) {
                val frac = s.toFloat() / segments
                val x = (frac * 2f - 1f) * radius
                val env = (1f - (frac * 2f - 1f) * (frac * 2f - 1f)).coerceAtLeast(0f)
                val waveY = sin(x / radius * 2.8f + phase) * amp * env
                val y = waveY + thickness * env * 0.7f
                path.lineTo(center.x + x, center.y + y)
            }
            path.close()
            rotate(degrees = tiltDeg, pivot = center) {
                drawPath(
                    path = path,
                    brush = brushes.ribbonBrushes[i],
                    alpha = if (isAi) 0.72f else 0.56f,
                    blendMode = BlendMode.Screen,
                )
            }
        }
        // Hot-core intersection glow.
        drawCircle(
            brush = brushes.hotCore,
            radius = radius * 0.56f,
            center = center,
            blendMode = BlendMode.Plus,
        )
        // Curved upper-left studio specular crescent.
        val insetTop = radius * 0.14f
        drawArc(
            brush = brushes.upperSpecular,
            startAngle = 198f,
            sweepAngle = 76f,
            useCenter = false,
            topLeft = Offset(center.x - radius + insetTop, center.y - radius + insetTop),
            size = Size((radius - insetTop) * 2f, (radius - insetTop) * 2f),
            style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round),
        )
        // Opposite lower-right refractive caustic arc.
        val insetBottom = radius * 0.10f
        drawArc(
            brush = brushes.causticArcBrush,
            startAngle = 18f,
            sweepAngle = 74f,
            useCenter = false,
            topLeft = Offset(center.x - radius + insetBottom, center.y - radius + insetBottom),
            size = Size((radius - insetBottom) * 2f, (radius - insetBottom) * 2f),
            style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    // 4. Crisp hairline directional Fresnel glass rim.
    val rimWidth = 1.0.dp.toPx()
    drawCircle(
        brush = brushes.rimBrush,
        radius = radius - rimWidth * 0.5f,
        center = center,
        style = Stroke(width = rimWidth),
    )
}
