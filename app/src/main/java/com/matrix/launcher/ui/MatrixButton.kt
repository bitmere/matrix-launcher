package com.matrix.launcher

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.res.painterResource
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.tv.material3.IconButton
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonBorder
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ColorScheme
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.LocalContentColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/** Semantic hierarchy is shared across settings, forms, headers and editors. */
internal enum class MatrixControlRole { Option, Action, Commit, Secondary, Destructive }

/** One visual treatment for every settings choice, command, navigation and form control. */
internal object MatrixControlStyle {
    val shape = RoundedCornerShape(50)
    val minHeight = 52.dp
    val padding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
    /** One-line heading actions (e.g. the compact AI summary Read action): a full
     * 52 dp control can consume a short results viewport, so the compact form
     * keeps one labelLarge line plus its focus border and leaves the grid room. */
    val compactMinHeight = 32.dp
    val compactPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
    val iconSize = 24.dp
    val inlineIconSize = 20.dp
    val toolbarButtonSize = 54.dp
    val headerButtonSize = 48.dp
    val toolbarSlotWidth = 60.dp
    val fieldHeight = 56.dp
    // Clear material over the existing dimmed backdrop: light defines the edge, not a dark fill.
    fun fill(colors: ColorScheme) = colors.onSurface.copy(alpha = matrixButtonFaceAlpha)
    fun stroke(colors: ColorScheme) = BorderStroke(.75.dp, Brush.linearGradient(listOf(
        colors.onSurface.copy(alpha = .60f), colors.onSurface.copy(alpha = .12f),
        colors.onSurface.copy(alpha = .36f))))
}

/** Only the focused, visible card draws the reflection. Keep older TVs idle after one pass. */
@Composable
internal fun rememberMatrixFocusRotation(focused: Boolean, enabled: Boolean = true): State<Float> {
    val rotation = remember { Animatable(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val visible = LocalMatrixSurfaceVisible.current
    val motion = LocalMatrixCapabilities.current.transitions
    val continuousLoop = enabled && LocalMatrixCapabilities.current.material == MatrixMaterialQuality.FULL
    LaunchedEffect(focused, lifecycle, enabled, continuousLoop, visible, motion) {
        if (!motion || !visible || !focused) rotation.snapTo(0f)
        else lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            rotation.snapTo(0f)
            // Skip focus glow sweeps on cards the user passes rapidly with D-pad taps.
            kotlinx.coroutines.delay(if (enabled) 160L else 80L)
            // Constrained TVs share the short focus transition instead of redrawing for 1.8 s.
            rotation.animateTo(if (enabled) 36f else 5f, tween(if (enabled) 1400 else 250, easing = LinearEasing))
            // Keep non-FULL TV GPUs (e.g. Mali-G52 STATIC) idle after the initial settle sweep.
            while (continuousLoop) {
                kotlinx.coroutines.delay(5000)
                rotation.animateTo(rotation.value + 180f, tween(9600, easing = LinearEasing))
                if (rotation.value >= 360f) rotation.snapTo(rotation.value - 360f)
            }
        }
    }
    return rotation.asState()
}

/** Cached artwork-coloured rim and soft outward plumes; no blur, bitmap or per-frame objects. */
internal class MatrixGlassBorder(private val bounds: android.graphics.RectF, private val radius: Float,
                                private val stroke: Float, palette: ArtworkPalette, private val spread: Float) {
    companion object {
        // One small bounded draw on Android 13+, instead of eight overlapping stroke draws.
        private const val GLOW = """
            uniform float2 center;
            uniform float2 halfSize;
            uniform float radius;
            uniform float spread;
            uniform float angle;
            layout(color) uniform half4 primary;
            layout(color) uniform half4 secondary;
            half4 main(float2 p) {
                float2 q = abs(p - center) - (halfSize - float2(radius));
                float d = length(max(q, float2(0))) + min(max(q.x, q.y), 0) - radius;
                if (d < 0 || d > spread) return half4(0);
                float a = atan(p.y - center.y, p.x - center.x) - angle;
                float peak = 0.5 + 0.5 * sin(a * 3);
                float reach = spread * (0.42 + 0.16 * peak);
                float fade = exp(-d * d / (reach * reach));
                float strength = fade * (0.18 + 0.62 * peak * peak);
                return mix(primary, secondary, 0.5 + 0.5 * sin(a)) * strength;
            }
        """

        @Volatile
        private var agslGlowUnsupported = false
    }
    private val matrix = android.graphics.Matrix()
    private fun luminous(color: Int): Int {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(color, hsv)
        hsv[2] = hsv[2].coerceAtLeast(.85f)
        return android.graphics.Color.HSVToColor(hsv)
    }
    private val primary = luminous(palette.primary)
    private val secondary = luminous(palette.secondary)
    private val light = androidx.core.graphics.ColorUtils.blendARGB(primary, android.graphics.Color.WHITE, .30f)
    private val shader = android.graphics.SweepGradient(bounds.centerX(), bounds.centerY(),
        intArrayOf(primary, light, android.graphics.Color.WHITE, light, secondary, primary),
        floatArrayOf(0f, .08f, .12f, .16f, .55f, 1f))
    private val plume = android.graphics.SweepGradient(bounds.centerX(), bounds.centerY(),
        intArrayOf(primary and 0x00ffffff, primary, primary and 0x00ffffff, secondary,
            secondary and 0x00ffffff, primary, primary and 0x00ffffff),
        floatArrayOf(0f, .12f, .32f, .50f, .70f, .87f, 1f))
    private val glowBounds = android.graphics.RectF(bounds).apply { inset(-spread, -spread) }
    // Keep one shader instance per border so concurrent focus crossfades never overwrite each other's uniforms.
    private var glowShaderTried = false
    private var glowShader: Any? = null
    @androidx.annotation.RequiresApi(33)
    private fun borderGlowShader(): android.graphics.RuntimeShader? {
        if (agslGlowUnsupported) return null
        if (!glowShaderTried) {
            glowShaderTried = true
            glowShader = runCatching {
                android.graphics.RuntimeShader(GLOW)
            }.getOrElse {
                agslGlowUnsupported = true
                android.util.Log.w("MatrixGlow", "Using compatible stroke glow", it)
                null
            }
        }
        return glowShader as? android.graphics.RuntimeShader
    }
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
    }
    fun drawGlow(canvas: android.graphics.Canvas, degrees: Float, alpha: Float = 1f, useAgslGlow: Boolean = true) {
        if (useAgslGlow && android.os.Build.VERSION.SDK_INT >= 33) {
            val activeShader = borderGlowShader()
            if (activeShader != null) {
                activeShader.setFloatUniform("center", bounds.centerX(), bounds.centerY())
                activeShader.setFloatUniform("halfSize", bounds.width() / 2, bounds.height() / 2)
                activeShader.setFloatUniform("radius", radius)
                activeShader.setFloatUniform("spread", spread)
                activeShader.setColorUniform("primary", primary)
                activeShader.setColorUniform("secondary", secondary)
                activeShader.setFloatUniform("angle", (degrees * Math.PI / 180).toFloat())
                paint.shader = activeShader
                paint.style = android.graphics.Paint.Style.FILL
                paint.alpha = (255 * alpha).toInt().coerceIn(0, 255)
                canvas.drawRect(glowBounds, paint)
                return
            }
        }
        matrix.setRotate(degrees, bounds.centerX(), bounds.centerY())
        plume.setLocalMatrix(matrix)
        paint.shader = plume
        paint.style = android.graphics.Paint.Style.STROKE
        // Two softly feathered rings preserve the luminous halo while cutting GPU overdraw in half on STATIC TVs.
        val rings = 2
        val step = spread / rings
        paint.strokeWidth = step + 2.5f
        for (band in 0 until rings) {
            val distance = step * (band + .5f)
            val fade = 1f - distance / spread
            paint.alpha = (255 * alpha * .34f * fade * fade).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(bounds.left - distance, bounds.top - distance,
                bounds.right + distance, bounds.bottom + distance, radius + distance, radius + distance, paint)
        }
    }
    fun draw(canvas: android.graphics.Canvas, degrees: Float, alpha: Float = 1f) {
        matrix.setRotate(degrees, bounds.centerX(), bounds.centerY())
        shader.setLocalMatrix(matrix)
        paint.shader = shader
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(bounds, radius, radius, paint)
    }
}

/** Caches one [MatrixGlassBorder] instance per card so glow/rim leaves skip redundant shader allocation. */
@Stable
internal class MatrixGlassBorderHolder {
    private var border: MatrixGlassBorder? = null
    private var width = -1f
    private var height = -1f
    private var offset = -1f
    private var radius = -1f
    private var stroke = -1f
    private var spread = -1f
    private var palette: ArtworkPalette? = null

    fun resolve(
        width: Float,
        height: Float,
        offset: Float,
        radius: Float,
        stroke: Float,
        spread: Float,
        palette: ArtworkPalette
    ): MatrixGlassBorder? {
        if (width <= 0f || height <= 0f) return null
        if (border == null ||
            this.width != width ||
            this.height != height ||
            this.offset != offset ||
            this.radius != radius ||
            this.stroke != stroke ||
            this.spread != spread ||
            this.palette != palette
        ) {
            this.width = width
            this.height = height
            this.offset = offset
            this.radius = radius
            this.stroke = stroke
            this.spread = spread
            this.palette = palette
            border = MatrixGlassBorder(
                android.graphics.RectF(0f - offset, 0f - offset, width + offset, height + offset),
                radius,
                stroke,
                palette,
                spread
            )
        }
        return border
    }
}

@Composable
internal fun MatrixButton(onClick: () -> Unit, modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null, role: MatrixControlRole = MatrixControlRole.Action,
    compact: Boolean = false, menuRow: Boolean = false,
    content: @Composable RowScope.() -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val minHeight = if (compact) MatrixControlStyle.compactMinHeight else MatrixControlStyle.minHeight
    val padding = if (compact) MatrixControlStyle.compactPadding else MatrixControlStyle.padding
    Button(onClick = onClick, onLongClick = onLongClick, interactionSource = interaction,
        modifier = modifier.matrixFocusScale(interaction).heightIn(min = minHeight),
        scale = ButtonDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
        shape = ButtonDefaults.shape(if (menuRow) MatrixCardDefaults.artworkShape else MatrixControlStyle.shape),
        colors = matrixControlColors(role, menuRow = menuRow), border = matrixControlBorder(role),
        contentPadding = padding) {
        androidx.tv.material3.ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Spacer(Modifier.height(minHeight - padding.calculateTopPadding() - padding.calculateBottomPadding()))
            if (role == MatrixControlRole.Commit) {
                Icon(painterResource(R.drawable.ic_matrix_check), null, Modifier.size(MatrixControlStyle.inlineIconSize))
                Spacer(Modifier.width(8.dp))
            }
            content()
        }
    }
}

/** Correct icon-only geometry; shares the text controls' visual tokens, never their row padding. */
@Composable
internal fun MatrixIconButton(icon: Int, label: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, role: MatrixControlRole = MatrixControlRole.Action, compact: Boolean = false, contentAlpha: Float = 1f, chrome: HomeGlassPolicy.ChromeTone? = null,
    quickAction: Boolean = false) {
    val inspection = LocalMatrixUiInspection.current
    val geometry = remember(label) { MatrixIconGeometry() }
    DisposableEffect(inspection, label) {
        inspection?.icons?.put(label, geometry)
        onDispose { if (inspection?.icons?.get(label) === geometry) inspection.icons.remove(label) }
    }
    val interaction = remember { MutableInteractionSource() }
    IconButton(onClick = onClick, interactionSource = interaction,
        modifier = modifier.matrixFocusScale(interaction).size(if (compact) MatrixControlStyle.headerButtonSize else MatrixControlStyle.toolbarButtonSize)
            .onGloballyPositioned { geometry.button = it.boundsInRoot() },
        shape = ButtonDefaults.shape(MatrixControlStyle.shape),
        scale = ButtonDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
        colors = if (quickAction && chrome != null) {
            // The toolbar owns one moving lens. Keep its wallpaper visible under every icon.
            val ink = Color(chrome.foreground)
            ButtonDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent,
                pressedContainerColor = ink.copy(alpha = .12f), contentColor = ink,
                focusedContentColor = ink, pressedContentColor = ink)
        } else matrixControlColors(role, chrome),
        border = if (quickAction) ButtonDefaults.border(border = Border.None, focusedBorder = Border.None)
            else matrixControlBorder(role, chrome)) {
        val contentColor = LocalContentColor.current
        val alpha = if (chrome != null && contentColor == Color(chrome.focusedGlyph)) 1f else contentAlpha
        Icon(painterResource(icon), label,
            Modifier.size(MatrixControlStyle.iconSize).onGloballyPositioned { geometry.icon = it.boundsInRoot() },
            tint = contentColor.copy(alpha = alpha))
    }
}

@Composable
private fun matrixControlColors(role: MatrixControlRole, chrome: HomeGlassPolicy.ChromeTone? = null, menuRow: Boolean = false): ButtonColors {
    if (chrome != null) {
        val foreground = Color(chrome.foreground)
        return ButtonDefaults.colors(
            containerColor = Color.Transparent, contentColor = foreground,
            focusedContainerColor = foreground, focusedContentColor = Color(chrome.focusedGlyph))
    }
    val colors = MaterialTheme.colorScheme
    val destructive = role == MatrixControlRole.Destructive
    val (focusedFill, focusedContent) = matrixFocusedControlColors(colors, role)
    return ButtonDefaults.colors(
        containerColor = if (destructive) colors.errorContainer else if (menuRow) Color.Transparent else MatrixControlStyle.fill(colors),
        contentColor = if (destructive) colors.onErrorContainer else colors.onSurface,
        focusedContainerColor = focusedFill, focusedContentColor = focusedContent)
}

internal fun matrixFocusedControlColors(colors: ColorScheme, role: MatrixControlRole): Pair<Color, Color> =
    if (role == MatrixControlRole.Destructive) colors.error to colors.onError else colors.primary to colors.onPrimary

@Composable
private fun matrixControlBorder(role: MatrixControlRole, chrome: HomeGlassPolicy.ChromeTone? = null): ButtonBorder {
    val colors = MaterialTheme.colorScheme
    val (border, focusedBorder) = matrixControlBorders(role, chrome?.let { Color(it.foreground) } ?: colors.onSurface, colors.error, colors.onErrorContainer)
    return ButtonDefaults.border(border = border, focusedBorder = focusedBorder)
}

/**
 * Pure border selection for [matrixControlBorder], so the choice is JVM-testable
 * without composition. The ordinary unfocused border is [Border.None]: rows are
 * separated by spacing and fill, not by a pale stroke. The destructive
 * unfocused border stays — it marks a destructive action, it is not white.
 */
internal fun matrixControlBorders(role: MatrixControlRole, onSurface: Color, error: Color,
                                  errorContainer: Color): Pair<Border, Border> {
    val border = if (role == MatrixControlRole.Destructive)
        Border(BorderStroke(1.dp, errorContainer.copy(alpha = .55f))) else Border.None
    val focusedBorder = Border(if (role == MatrixControlRole.Destructive)
        BorderStroke(1.5.dp, error) else BorderStroke(1.15.dp, onSurface.copy(alpha = .88f)))
    return border to focusedBorder
}

/** Titles and supporting text share a leading edge, rhythm and focus-aware foreground. */
@Composable
internal fun MatrixRowText(title: String, detail: String, modifier: Modifier = Modifier) {
    if (detail.isBlank()) {
        Text(title, modifier = modifier, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodyMedium,
                color = LocalContentColor.current.copy(alpha = .84f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
