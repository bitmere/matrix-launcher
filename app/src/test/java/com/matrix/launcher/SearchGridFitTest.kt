package com.matrix.launcher

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchGridFitTest {
    @Test fun portraitAndLandscapeLeaveRoomForLargeCaptions() {
        for (height in listOf(280, 360, 480)) {
            for (font in listOf(1f, 1.25f)) {
                val portrait = gridArtworkLimit(height.dp, true, font).value
                val landscape = gridArtworkLimit(height.dp, false, font).value
                val budget = height - 40 - 110 * font
                assertTrue(portrait * 1.5f <= budget + .01f)
                assertTrue(landscape * 9 / 16 <= budget + .01f)
            }
        }
    }

    @Test fun shortAiGridKeepsTheSharedFourColumnPoster() {
        val preferred = MatrixLayout.preferredPortraitWidth(960.dp, 4)
        val ceiling = MatrixLayout.portraitCeiling(4, 960.dp)
        val slot = MatrixLayout.cardWidth(900.dp, 4, 12.dp)
        val shortLimit = gridArtworkLimit(280.dp, true, 1f)
        assertTrue(shortLimit < preferred)
        assertEquals(preferred.value, gridPosterWidth(slot, preferred, shortLimit, ceiling).value, .001f)
        assertTrue(gridPosterWidth(slot, preferred, shortLimit, ceiling) > shortLimit)
    }

    @Test fun roomyGridGrowsPosterUpToTheSizeCeiling() {
        val preferred = MatrixLayout.preferredPortraitWidth(960.dp, 4)
        val ceiling = MatrixLayout.portraitCeiling(4, 960.dp)
        val slot = MatrixLayout.cardWidth(900.dp, 4, 12.dp)
        val roomy = gridArtworkLimit(420.dp, true, 1f)
        assertTrue(roomy > preferred)
        assertEquals(minOf(roomy, ceiling, slot).value, gridPosterWidth(slot, preferred, roomy, ceiling).value, .001f)
        assertTrue(gridPosterWidth(slot, preferred, roomy, ceiling) <= ceiling)
    }

    @Test fun posterNeverExceedsANarrowSlot() {
        val preferred = MatrixLayout.preferredPortraitWidth(960.dp, 4)
        val ceiling = MatrixLayout.portraitCeiling(4, 960.dp)
        assertEquals(80f, gridPosterWidth(80.dp, preferred, 140.dp, ceiling).value, .001f)
    }
}
