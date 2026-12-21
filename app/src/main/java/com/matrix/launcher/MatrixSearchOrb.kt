package com.matrix.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlin.math.cos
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
            lower.contains("curating") -> 2
        lower.contains("tool") || lower.contains("web") || lower.contains("stream") ||
            lower.contains("platform context") || lower.contains("live details") -> 1
        else -> 0
    }
}

/**
 * Centered Liquid Glass AI / Search status stage inspired by Apple Liquid Glass & Siri Orb.
 * Uses pure GPU-friendly Canvas gradients (zero saveLayer/clipPath) so it glides at 60 fps
 * on both API 33+ FULL and STATIC TV devices like TCL G08.
 */
@Composable
internal fun MatrixSearchOrbStage(
    progress: String,
    provider: MatrixSearchProvider,
    aiModel: String,
    aiProviderLabel: String,
    query: String = "",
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
    val pillRim = remember(colors.onSurface) {
        Brush.linearGradient(
            0f to Color(0x70F4F9FF),
            0.45f to Color(0x14FFFFFF),
            1f to Color(0x36CBEBFF),
        )
    }
    val pillFill = Color(GlassContrast.over(colors.onSurface.toArgb(), 0.08, tone.fill))
    val eyebrow = stringResource(
        if (isAi) R.string.search_progress_ai_discovery else R.string.search_progress_searching
    ).uppercase()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            MatrixLiquidSiriOrb(
                size = if (isAi) 136.dp else 88.dp,
                isAi = isAi,
            )

            // Frosted capsule eyebrow pill (no heavy developer card or terminal log box).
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
                    color = foreground.copy(alpha = 0.88f),
                    maxLines = 1,
                )
            }

            AnimatedContent(
                targetState = statusText,
                transitionSpec = {
                    (fadeIn(tween(240)) + slideInVertically(tween(240)) { h -> h / 3 })
                        .togetherWith(fadeOut(tween(120)))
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
                // Sleek 4-stage liquid progress indicator (Thinking, Researching, Curating, Artwork).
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
        }
    }
}

/**
 * Multi-layered Liquid Glass Siri-inspired sphere rendered on a single Canvas draw pass:
 * ambient iridescent halo, dark crystal core, 4 counter-rotating silk plasma lobes,
 * bottom-right caustic bounce, crisp top-left concave specular highlight, and
 * directional hairline Fresnel rim. Animation values are read only in draw/layout phase.
 */
@Composable
internal fun MatrixLiquidSiriOrb(
    size: Dp,
    isAi: Boolean,
    modifier: Modifier = Modifier,
) {
    val animated = LocalMatrixCapabilities.current.transitions
    val phaseState = if (animated) {
        val transition = rememberInfiniteTransition(label = "liquidSiriOrb")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (Math.PI * 2.0).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isAi) 5200 else 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbPhase",
        )
    } else remember { mutableFloatStateOf(0.85f) }

    val breatheState = if (animated) {
        val transition = rememberInfiniteTransition(label = "liquidSiriBreathe")
        transition.animateFloat(
            initialValue = 0.965f,
            targetValue = 1.035f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "orbBreathe",
        )
    } else remember { mutableFloatStateOf(1f) }

    val haloTintA = if (isAi) Color(0x4240EAFF) else Color(0x2EA6DCFF)
    val haloTintB = if (isAi) Color(0x24C86CFF) else Color(0x1680B8FF)
    val lobeCyan = if (isAi) Color(0xD848F2FF) else Color(0xBA9AE4FF)
    val lobeIris = if (isAi) Color(0xCC707BFF) else Color(0xA47DA8FF)
    val lobeOrchid = if (isAi) Color(0xC6E56EFF) else Color(0x88CBE8FF)
    val lobeRose = if (isAi) Color(0xB8FF96BD) else Color(0x70E8F6FF)

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                val s = breatheState.value
                scaleX = s
                scaleY = s
            }
            .drawWithCache {
                val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
                val radius = this.size.minDimension * 0.5f
                val haloBrush = Brush.radialGradient(
                    0f to haloTintA,
                    0.52f to haloTintB,
                    1f to Color.Transparent,
                    center = center,
                    radius = radius * 1.62f,
                )
                val coreBrush = Brush.radialGradient(
                    0f to Color(0xF01C2742),
                    0.62f to Color(0xF4101626),
                    1f to Color(0xFA090D18),
                    center = Offset(center.x - radius * 0.16f, center.y - radius * 0.18f),
                    radius = radius,
                )
                val specularBrush = Brush.radialGradient(
                    0f to Color(0xB5F6FBFF),
                    0.45f to Color(0x42E8F6FF),
                    1f to Color.Transparent,
                    center = Offset(center.x - radius * 0.34f, center.y - radius * 0.36f),
                    radius = radius * 0.48f,
                )
                val causticBrush = Brush.radialGradient(
                    0f to if (isAi) Color(0x66B8A8FF) else Color(0x52D8F2FF),
                    0.55f to if (isAi) Color(0x2856E8FF) else Color(0x1E9AD4FF),
                    1f to Color.Transparent,
                    center = Offset(center.x + radius * 0.30f, center.y + radius * 0.36f),
                    radius = radius * 0.58f,
                )
                val rimWidth = 1.1.dp.toPx()
                val rimStroke = Stroke(width = rimWidth)
                val rimBrush = Brush.linearGradient(
                    0f to Color(0xE8F6FBFF),
                    0.26f to Color(0x6678F0FF),
                    0.50f to Color(0x18FFFFFF),
                    0.76f to if (isAi) Color(0x88DA82FF) else Color(0x5C9CDFFF),
                    1f to Color(0xAA78EFFF),
                    start = Offset(center.x - radius, center.y - radius),
                    end = Offset(center.x + radius, center.y + radius),
                )
                val innerBevelStroke = Stroke(width = 1.8.dp.toPx())
                val innerBevelBrush = Brush.linearGradient(
                    0f to Color.Transparent,
                    0.55f to Color.Transparent,
                    1f to Color(0x36000000),
                    start = Offset(center.x - radius, center.y - radius),
                    end = Offset(center.x + radius, center.y + radius),
                )
                val lobeRadius = radius * 0.64f
                val lobeBrushes = arrayOf(
                    Brush.radialGradient(listOf(lobeCyan, Color.Transparent), Offset.Zero, lobeRadius),
                    Brush.radialGradient(listOf(lobeIris, Color.Transparent), Offset.Zero, lobeRadius),
                    Brush.radialGradient(listOf(lobeOrchid, Color.Transparent), Offset.Zero, lobeRadius),
                    Brush.radialGradient(listOf(lobeRose, Color.Transparent), Offset.Zero, lobeRadius),
                )

                onDrawBehind {
                    val phase = phaseState.value
                    // 1. Soft breathing outer ambient aura.
                    drawCircle(haloBrush, radius = radius * 1.62f, center = center)
                    // 2. Dark optical crystal sphere body.
                    drawCircle(coreBrush, radius = radius, center = center)
                    // 3. Four counter-orbiting fluid plasma lobes kept smoothly inside the sphere.
                    val orbit = radius * 0.28f
                    for (i in lobeBrushes.indices) {
                        val speed = when (i) {
                            0 -> 1.0f
                            1 -> -1.0f
                            2 -> 2.0f
                            else -> -1.0f
                        }
                        val offsetAngle = i * (Math.PI * 0.5).toFloat()
                        val a = phase * speed + offsetAngle
                        val lx = center.x + cos(a) * orbit * if (i % 2 == 0) 1f else 0.78f
                        val ly = center.y + sin(a * if (i == 2) 0.5f else 1f) * orbit * if (i % 2 == 0) 0.74f else 1f
                        withTransform({ translate(lx, ly) }) {
                            drawCircle(lobeBrushes[i], radius = lobeRadius, center = Offset.Zero)
                        }
                    }
                    // 4. Internal caustic bounce opposite key light.
                    drawCircle(causticBrush, radius = radius * 0.58f,
                        center = Offset(center.x + radius * 0.30f, center.y + radius * 0.36f))
                    // 5. Recessed inner glass bevel shadow.
                    drawCircle(innerBevelBrush, radius = radius - 1.dp.toPx(), center = center, style = innerBevelStroke)
                    // 6. Concave top-left crystal specular glint.
                    drawCircle(specularBrush, radius = radius * 0.48f,
                        center = Offset(center.x - radius * 0.34f, center.y - radius * 0.36f))
                    // 7. Directional hairline Fresnel glass rim.
                    drawCircle(rimBrush, radius = radius - rimWidth * 0.5f, center = center, style = rimStroke)
                }
            },
    )
}
