package com.matrix.launcher

import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

private val toolbarBlur = HazeBlurStyle {
    blurRadius(14.dp)
    alpha(HomeGlassPolicy.liveOpacity)
    noiseFactor(0f)
    colorEffects(emptyList())
}

@Composable
internal fun Modifier.homeToolbarGlass(path: HeaderTreatment, haze: HazeState, wallpaperReady: Boolean): Modifier {
    val source = LocalMatrixGlassSource.current
    val foreground = MaterialTheme.colorScheme.onSurface.toArgb()
    val view = LocalView.current
    var offset by remember { mutableStateOf(Offset.Zero) }
    var windowSize by remember { mutableStateOf(IntSize.Zero) }
    val window = remember { RectF() }
    val local = remember { RectF() }
    val dim = GlassDim()
    val shape = MatrixGlass.toolbarShape
    return dropShadow(shape, Shadow(radius = 6.dp, color = Color.Black.copy(alpha = .12f), offset = DpOffset(0.dp, 2.dp)))
        .clip(shape)
        .onGloballyPositioned {
            offset = it.positionInWindow()
            windowSize = IntSize(view.rootView.width, view.rootView.height)
        }
        .then(if (path == HeaderTreatment.LIVE) Modifier.hazeBlur(input = HazeInput.Sources(haze), style = toolbarBlur) else Modifier)
        .drawWithCache {
            val dimMinimum = dim.minimumThrough((offset.y + size.height) / windowSize.height.coerceAtLeast(1))
            val scrim = HomeGlassPolicy.toolbarScrim(foreground, HomeGlassPolicy.toolbarMaximum(wallpaperReady, dimMinimum, path))
            val fill = MatrixGlass.toolbarFill(scrim)
            val edge = Brush.verticalGradient(0f to Color.White.copy(alpha = scrim.highlightAlpha.toFloat()),
                .6f to Color.Transparent, endY = size.height)
            window.set(-offset.x, -offset.y, windowSize.width - offset.x, windowSize.height - offset.y)
            local.set(0f, 0f, size.width, size.height)
            onDrawWithContent {
                if (path == HeaderTreatment.FROST) drawLocalFrost {
                    drawIntoCanvas { source?.drawFrost(it.nativeCanvas, window, HomeGlassPolicy.frostOpacity, local) }
                }
                drawRect(fill)
                drawContent()
                if (scrim.highlightAlpha > 0.0) {
                    val stroke = MatrixGlass.edgeWidth.toPx()
                    // Center the stroke on the clipped perimeter so its visible half is inside the glass.
                    drawRoundRect(edge, cornerRadius = CornerRadius(MatrixGlass.toolbarCorner.toPx()), style = Stroke(stroke * 2))
                }
            }
        }
}

@Composable
internal fun homeTextFill(foreground: Color, wallpaper: Boolean, dim: Float = GlassDim().middle, minimum: Double = 0.0): Color =
    remember(foreground, wallpaper, dim, minimum) {
        val scrim = HomeGlassPolicy.textScrim(foreground.toArgb(), HomeGlassPolicy.backdropMaximum(wallpaper, dim), minimum)
        Color(scrim.base).copy(alpha = scrim.alpha.toFloat())
    }

internal fun Modifier.homeTextFade(color: Color, fade: Dp = 24.dp): Modifier {
    if (color.alpha == 0f) return this
    return drawWithCache {
        val side = fade.toPx()
        val vertical = (fade / 3).toPx()
        val stops = intArrayOf(0, color.toArgb(), color.toArgb(), 0)
        fun positions(length: Float, edge: Float) = floatArrayOf(0f, edge / (length + edge * 2), 1f - edge / (length + edge * 2), 1f)
        val horizontal = LinearGradient(-side, 0f, size.width + side, 0f, stops,
            positions(size.width, side), Shader.TileMode.CLAMP)
        val mask = LinearGradient(0f, -vertical, 0f, size.height + vertical, intArrayOf(0, -1, -1, 0),
            positions(size.height, vertical), Shader.TileMode.CLAMP)
        val brush = ShaderBrush(ComposeShader(horizontal, mask, PorterDuff.Mode.DST_IN))
        onDrawBehind {
            drawRect(brush, topLeft = Offset(-side, -vertical), size = Size(size.width + side * 2, size.height + vertical * 2))
        }
    }
}

/** Window-relative sampling works separately in Home and Dialog; never compare their coordinates. */
@Composable
internal fun Modifier.matrixGlassSurface(role: MatrixGlass.Role, frost: Boolean = true): Modifier {
    val source = LocalMatrixGlassSource.current
    val capabilities = LocalMatrixCapabilities.current
    val colors = MaterialTheme.colorScheme
    val analysis = source?.analysis ?: WallpaperAnalysis.Empty
    val material = remember(role, analysis, colors.onSurface) { MatrixGlass.material(role, analysis, colors.onSurface) }
    val view = LocalView.current
    var offset by remember { mutableStateOf(Offset.Zero) }
    val bounds = remember { RectF() }
    return onGloballyPositioned { offset = it.positionInWindow() }.drawBehind {
        drawGlassBackground(capabilities.material, frost, source?.blurred != null, {
            drawRect(Color(material.scrim.base))
        }) {
            bounds.set(-offset.x, -offset.y, view.rootView.width - offset.x, view.rootView.height - offset.y)
            drawIntoCanvas { source?.drawFrost(it.nativeCanvas, bounds) }
        }
        drawRect(material.fill)
        // A partial top edge, not an outer poster border.
        drawLine(material.edgeLight, Offset.Zero, Offset(size.width, 0f), MatrixGlass.edgeWidth.toPx())
    }
}

internal inline fun DrawScope.drawGlassBackground(
    quality: MatrixMaterialQuality, frost: Boolean, frostReady: Boolean,
    drawSolid: () -> Unit, drawFrost: () -> Unit
) {
    when {
        quality == MatrixMaterialQuality.CHEAP || !frostReady -> drawSolid()
        frost -> drawLocalFrost(drawFrost)
    }
}

internal inline fun DrawScope.drawLocalFrost(draw: () -> Unit) = clipRect { draw() }
