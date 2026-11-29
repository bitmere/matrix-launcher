package com.matrix.launcher

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.lazy.LazyListState

/** ADB-only logical diagnostics: no titles, account identifiers, media links or credentials. */
internal class MatrixUiInspection {
    var page = "home"
        set(value) { if (field != value) { focusedOption = -1; focusedState = "none" }; field = value }
    var focusedOption = -1
    var focusedState = "none"
    val icons = mutableMapOf<String, MatrixIconGeometry>()
    val rows = mutableMapOf<String, MatrixRowGeometry>()
    var homeRow = -1
    var homeCard = -1
    var homeColumn: LazyListState? = null
    var deferredRepeats = 0
    var navigationDowns = 0
    var navigationRepeats = 0
    var traceHomeNavigation = false
    var homeMaterial = MatrixMaterialQuality.STATIC
    var headerPath = HeaderTreatment.SOLID
    var materialChanges = 0
        private set
    var gpuQualified: Boolean? = null
    var wallpaperReady = false
    var frostReady = false
    var readyGeneration: Long? = null
    var focusedTool = "none"
    var verticalMove: VerticalMove? = null
    var searchProvider = "none"
    var searchResults = 0
    var searchBusy = false

    fun updateHomeMaterial(tier: MatrixMaterialQuality, path: HeaderTreatment, wallpaper: Boolean, frost: Boolean, generation: Long?) {
        if (tier != homeMaterial || path != headerPath) materialChanges++
        homeMaterial = tier
        headerPath = path
        wallpaperReady = wallpaper
        frostReady = frost
        readyGeneration = generation
    }

    fun homeFocus() = if (homeRow == -1) "toolbar/$focusedTool" else "row=$homeRow/card=$homeCard"

    class VerticalMove(val key: String, val repeat: Int, val source: String) {
        var target = "default"
        var result = "pending"
        fun summary() = "key=$key repeat=$repeat source=$source target=$target result=$result"
    }

    fun verticalSummary(): String {
        val state = homeColumn ?: return "pending"
        val info = state.layoutInfo
        return "first=${state.firstVisibleItemIndex} offset=${state.firstVisibleItemScrollOffset} last=${info.visibleItemsInfo.lastOrNull()?.index ?: -1} total=${info.totalItemsCount} scrolling=${state.isScrollInProgress} downs=$navigationDowns repeats=$navigationRepeats deferred=$deferredRepeats"
    }
}
internal val LocalMatrixUiInspection = staticCompositionLocalOf<MatrixUiInspection?> { null }

/** Read layout only when requested by ADB; no per-frame Compose state or media identifiers. */
internal class MatrixRowGeometry(private val state: LazyListState, private val columns: Int, private val width: Int) {
    fun summary(): String {
        val info = state.layoutInfo
        val end = info.viewportEndOffset - info.afterContentPadding
        val visible = info.visibleItemsInfo.filter { it.offset + it.size > 0 && it.offset < end }
        val partial = visible.count { it.offset < -1 || it.offset + it.size > end + 1 }
        return "slots=$columns width=$width viewport=${info.viewportSize.width} first=${visible.firstOrNull()?.index ?: -1} last=${visible.lastOrNull()?.index ?: -1} partial=$partial scrolling=${state.isScrollInProgress}"
    }
}

internal class MatrixIconGeometry {
    var button: Rect? = null
    var icon: Rect? = null
    fun summary(): String {
        val frame = button ?: return "pending"
        val glyph = icon ?: return "pending"
        return "button=${frame.width}x${frame.height} icon=${glyph.width}x${glyph.height} offset=${glyph.center.x-frame.center.x},${glyph.center.y-frame.center.y}"
    }
}
