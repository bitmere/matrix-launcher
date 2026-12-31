package com.matrix.launcher

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Reveal clipped edges, but keep an already-visible card and its surrounding Home context in place. */
internal object ComposeRevealPolicy {
    /** Let a held D-pad advance again when its previous reveal has settled; never queue repeats. */
    fun deferRepeat(repeat: Int, scrolling: Boolean, movingFocus: Boolean = false): Boolean =
        repeat > 0 && (scrolling || movingFocus)

    fun distance(offset: Float, extent: Float, viewport: Float, inset: Float = 0f): Float {
        if (viewport <= 0f || extent <= 0f) return 0f
        // An oversized target cannot fit at both edges. Align its start without oscillating.
        if (extent >= viewport) return offset
        val edge = inset.coerceIn(0f, (viewport - extent) / 2f)
        return when {
            offset < edge -> offset - edge
            offset + extent > viewport - edge -> offset + extent - viewport + edge
            else -> 0f
        }
    }

    /** Top-align atomic content rows cleanly while leaving already-aligned rows stationary on horizontal moves. */
    fun contentRowDistance(offset: Float, extent: Float, viewport: Float): Float {
        if (viewport <= 0f || extent <= 0f) return 0f
        return offset
    }
}

/** A Home card gets the safe list height, then measures its actual text before sizing its artwork. */
internal object HomePosterLayout {
    fun favoritesAnchor(viewport: Int, topInset: Int, favoritesHeight: Int, playbackHeight: Int): Int? {
        val favoritesExtent = topInset + favoritesHeight
        if (favoritesHeight <= 0 || favoritesExtent > viewport) return null
        return if (favoritesExtent + playbackHeight <= viewport) 0 else 1
    }

    /**
     * Computes open wallpaper space above the hero dock so the dock sits near the bottom
     * on initial landing and pushes the first content row below the viewport fold.
     */
    fun heroTopSpace(
        viewportHeight: Dp,
        favoritesHeight: Dp,
        playbackHeight: Dp,
        bottomGap: Dp,
        minHeroGap: Dp,
        maxHeroGap: Dp,
    ): Dp {
        val upper = maxHeroGap.coerceAtLeast(minHeroGap)
        val available = viewportHeight - favoritesHeight - playbackHeight - bottomGap
        return available.coerceIn(minHeroGap, upper)
    }

    /**
     * Expands the trailing hero gap on tall viewports when [heroTopSpace] reaches [maxHeroGap]
     * so the first content row stays cleanly below the viewport fold.
     */
    fun heroBottomSpace(
        viewportHeight: Dp,
        heroTopSpace: Dp,
        favoritesHeight: Dp,
        playbackHeight: Dp,
        minBottomGap: Dp,
    ): Dp = maxOf(minBottomGap, viewportHeight - heroTopSpace - favoritesHeight - playbackHeight)

    /** Budgets channel row card heights after reserving space for the row heading. */
    fun rowSafeViewport(viewportHeight: Dp, headingHeight: Dp): Dp =
        (viewportHeight - headingHeight.coerceAtLeast(0.dp)).coerceAtLeast(1.dp)

    fun safeHeight(viewport: Int, rowInset: Int, focusScale: Float): Int =
        ((viewport - 2 * rowInset) / focusScale).toInt()

    fun previewHeight(
        available: Int, rowInset: Int, captionHeight: Int, minimumFrame: Int, focusScale: Float,
    ): Int? = available.takeIf { safeHeight(it, rowInset, focusScale) - captionHeight >= minimumFrame }

    fun artworkWidth(
        preferredWidth: Int, aspect: Float, safeHeight: Int, titleHeight: Int, captionHeight: Int, minimumFrame: Int,
    ): Int {
        val fullCaptionBudget = safeHeight - captionHeight
        val budget = if (fullCaptionBudget >= minimumFrame) fullCaptionBudget else safeHeight - titleHeight
        // Leave an image and its outline even if the complete card has to start-align on a very short screen.
        return (budget.coerceAtLeast(minimumFrame) * aspect).toInt().coerceIn(1, preferredWidth)
    }
}
