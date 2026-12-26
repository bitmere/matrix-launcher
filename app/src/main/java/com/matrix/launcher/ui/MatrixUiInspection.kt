package com.matrix.launcher

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.LayoutCoordinates
import kotlin.math.roundToInt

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
    var homeViewportBounds: LayoutCoordinates? = null
    var firstFavoriteBounds: LayoutCoordinates? = null
    var firstChannelHeading: LayoutCoordinates? = null
    var firstChannelCard: MatrixHomeCardBounds? = null
    var focusedChannelCard: MatrixHomeCardBounds? = null
    var deferredRepeats = 0
    var navigationDowns = 0
    var navigationRepeats = 0
    var entryChannelPinned = false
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
    val wallpaperTiming = WallpaperTiming()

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

    fun homeLayoutSummary() = "viewport=${homeViewportBounds.homeBoundsSummary()} " +
        "firstFavoriteArt=${firstFavoriteBounds.homeBoundsSummary()} " +
        "firstChannelHeading=${firstChannelHeading.homeBoundsSummary()} " +
        "firstChannel=${firstChannelCard?.summary() ?: "pending"} " +
        "focusedChannel=${focusedChannelCard?.takeIf { homeRow > 0 }?.summary() ?: "pending"}"

    fun verticalSummary(): String {
        val state = homeColumn ?: return "pending"
        val info = state.layoutInfo
        return "first=${state.firstVisibleItemIndex} offset=${state.firstVisibleItemScrollOffset} last=${info.visibleItemsInfo.lastOrNull()?.index ?: -1} total=${info.totalItemsCount} scrolling=${state.isScrollInProgress} downs=$navigationDowns repeats=$navigationRepeats deferred=$deferredRepeats entryPinned=$entryChannelPinned"
    }
}
internal val LocalMatrixUiInspection = staticCompositionLocalOf<MatrixUiInspection?> { null }

/** Activity-relative elapsed milliseconds. Updates occur at work boundaries, never during drawing. */
internal class WallpaperTiming {
    private val started = android.os.SystemClock.elapsedRealtime()
    private var pathMs = -1L
    private var boundsMs = -1L
    private var decodeStartMs = -1L
    private var decodeEndMs = -1L
    private var sharpMs = -1L
    private var frostMs = -1L
    private var pressureMs = -1L
    private var pressureRecoveryMs = -1L
    private var decodeAttempts = 0
    private var pressureEvents = 0

    private fun elapsed() = android.os.SystemClock.elapsedRealtime() - started
    fun pathReady() { if (pathMs < 0) pathMs = elapsed() }
    fun boundsReady() { if (boundsMs < 0) boundsMs = elapsed() }
    fun decodeStarted() { decodeAttempts++; decodeStartMs = elapsed(); decodeEndMs = -1L }
    fun decodeFinished() { decodeEndMs = elapsed(); if (sharpMs < 0) sharpMs = decodeEndMs }
    fun frostReady() { if (frostMs < 0) frostMs = elapsed() }
    fun pressured() { pressureEvents++; if (pressureMs < 0) pressureMs = elapsed() }
    fun recovered() { if (pressureRecoveryMs < 0) pressureRecoveryMs = elapsed() }

    fun summary(): String =
        "pathMs=$pathMs boundsMs=$boundsMs decodeAttempts=$decodeAttempts lastDecodeStartMs=$decodeStartMs " +
            "lastDecodeEndMs=$decodeEndMs firstSharpPublishedMs=$sharpMs firstFrostPublishedMs=$frostMs " +
            "pressureEvents=$pressureEvents firstPressureMs=$pressureMs firstRecoveryMs=$pressureRecoveryMs"
}

internal class MatrixHomeCardBounds {
    var card: LayoutCoordinates? = null
    var artwork: LayoutCoordinates? = null
    var title: LayoutCoordinates? = null

    fun summary() = "card:${card.homeBoundsSummary()}/art:${artwork.homeBoundsSummary()}/title:${title.homeBoundsSummary()}"
}

private fun LayoutCoordinates?.homeBoundsSummary(): String {
    if (this == null || !isAttached) return "pending"
    return runCatching {
        val start = localToRoot(Offset.Zero)
        val end = localToRoot(Offset(size.width.toFloat(), size.height.toFloat()))
        if (!start.isSpecified || !end.isSpecified) "pending"
        else "${start.x.roundToInt()},${start.y.roundToInt()},${end.x.roundToInt()},${end.y.roundToInt()}"
    }.getOrDefault("pending")
}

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
