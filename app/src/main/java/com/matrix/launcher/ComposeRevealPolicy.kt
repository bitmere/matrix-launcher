package com.matrix.launcher

/** Reveal clipped edges, but keep an already-visible card and its surrounding Home context in place. */
internal object ComposeRevealPolicy {
    /** Let a held D-pad advance again when its previous reveal has settled; never queue repeats. */
    fun deferRepeat(repeat: Int, scrolling: Boolean): Boolean = repeat > 0 && scrolling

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
}

/** A Home card gets the safe list height, then measures its actual text before sizing its artwork. */
internal object HomePosterLayout {
    fun favoritesAnchor(viewport: Int, topInset: Int, favoritesHeight: Int, playbackHeight: Int): Int? {
        val favoritesExtent = topInset + favoritesHeight
        if (favoritesHeight <= 0 || favoritesExtent > viewport) return null
        return if (favoritesExtent + playbackHeight <= viewport) 0 else 1
    }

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
