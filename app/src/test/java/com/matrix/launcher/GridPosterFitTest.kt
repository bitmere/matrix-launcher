package com.matrix.launcher

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class GridPosterFitTest {
    @Test fun captionHeightFollowsTheLinesTheCardDraws() {
        val titleOnly = gridCaptionHeight(20.dp, 16.dp, titleLines = 1, metadata = false, summary = false, compact = false)
        val withDetails = gridCaptionHeight(20.dp, 16.dp, titleLines = 1, metadata = true, summary = true, compact = false)
        assertEquals(32.dp, titleOnly)
        assertEquals(67.dp, withDetails)
    }

    @Test fun posterKeepsCardSizeInsideTheColumn() {
        assertEquals(99.dp, gridPortraitPosterWidth(99.dp, 160.dp))
        assertEquals(72.dp, gridPortraitPosterWidth(99.dp, 72.dp))
    }
}
