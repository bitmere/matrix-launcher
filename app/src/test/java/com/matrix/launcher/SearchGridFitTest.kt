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

    @Test fun mediaGridsUseTheCardSizeColumnCount() {
        assertEquals(3, gridMediaColumns(3))
        assertEquals(5, gridMediaColumns(5))
        assertEquals(6, gridMediaColumns(6))
        assertEquals(3, gridMediaColumns(1))
        assertEquals(6, gridMediaColumns(9))
    }

    @Test fun posterWidthFollowsCardSizeAndFitsTheColumn() {
        val preferred = MatrixLayout.preferredPortraitWidth(960.dp, 5)
        val slot = MatrixLayout.cardWidth(900.dp, 5, 12.dp)
        assertEquals(preferred.value, gridPosterWidth(slot, preferred).value, .001f)
        assertEquals(80f, gridPosterWidth(80.dp, preferred).value, .001f)
        assertTrue(preferred < slot)
    }
}
