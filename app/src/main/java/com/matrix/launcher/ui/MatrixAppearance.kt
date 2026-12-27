package com.matrix.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/** Process-local visual state only; theme roles and the rest of the UI do not subscribe to it. */
internal object MatrixAppearance {
    var palette by mutableStateOf<ArtworkPalette?>(null)
    fun focusApp(color: Int) {
        val next = ArtworkPalette.app(color)
        if (palette != next) palette = next
    }
    fun focusPalette(next: ArtworkPalette) {
        if (palette != next) palette = next
    }
}

@Composable
internal fun MatrixPanel(wide: Boolean = false, page: String = "", depth: Int = 0, content: @Composable BoxScope.() -> Unit) {
    val shape = if (wide) RectangleShape else RoundedCornerShape(topStart = MatrixLayout.panelCorner, bottomStart = MatrixLayout.panelCorner)
    val analysis = LocalMatrixGlassSource.current?.analysis ?: WallpaperAnalysis.Empty
    val foreground = androidx.tv.material3.MaterialTheme.colorScheme.onSurface
    val glassBorder = remember(analysis, foreground) {
        MatrixGlass.panelMaterial(analysis, foreground).edgeLight
    }
    MatrixBackdropSurface(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (wide) Modifier.fillMaxWidth() else Modifier.width(MatrixLayout.panelWidth))
            .clip(shape)
            // Only floating side-drawer panels get an outer glass rim; full-screen pages should bleed seamlessly edge-to-edge.
            .then(if (!wide) Modifier.border(width = MatrixGlass.edgeWidth, brush = glassBorder, shape = shape) else Modifier),
        panel = true
    ) {
        // Move only the incoming content. Never retain a second focus tree or fade the whole screen.
        val motion = LocalMatrixCapabilities.current.transitions
        var previousDepth by remember { mutableIntStateOf(0) }
        var previousPage by remember { mutableStateOf("") }
        val progress = remember(page, depth, motion) {
            Animatable(if (!motion || page == previousPage) 1f else 0f)
        }
        val slideDirection = remember(page, depth, motion) {
            if (!motion || previousPage.isEmpty() || depth >= previousDepth) 1f else -1f
        }
        SideEffect {
            previousDepth = depth
            previousPage = page
        }
        LaunchedEffect(progress) {
            if (progress.value < 1f) progress.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
        }
        val rtlSign = if (androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
        val transitionModifier = if (motion) Modifier.graphicsLayer {
            val t = progress.value
            val remaining = 1f - t
            val distance = if (wide) 12.dp.toPx() else 18.dp.toPx()
            translationX = rtlSign * slideDirection * distance * remaining
            alpha = if (wide) 0.84f + 0.16f * t else 0.72f + 0.28f * t
        } else Modifier
        val verticalInset = if (page == "search") 10.dp else MatrixLayout.panelVerticalInset
        Box(Modifier.fillMaxSize().then(transitionModifier)
            .padding(horizontal = MatrixLayout.panelInset, vertical = verticalInset), content = content)
    }
}

/** Cancel obsolete artwork/app color requests; coalesce rapid D-pad repeats before updating global palette. */
@Composable
internal fun rememberMatrixArtworkFocus(repository: ComposeHomeRepository, active: Boolean = true): (String) -> Unit {
    val image = remember { MutableStateFlow("") }
    LaunchedEffect(repository, active) {
        if (active) image.collectLatest { uri ->
            if (uri.isEmpty()) return@collectLatest
            delay(90)
            if (uri.startsWith("app:")) {
                uri.removePrefix("app:").toIntOrNull()?.let(MatrixAppearance::focusApp)
            } else {
                repository.palette(uri)?.let(MatrixAppearance::focusPalette)
            }
        }
    }
    return remember { { image.value = it } }
}
