package com.matrix.launcher

import androidx.compose.ui.unit.dp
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
}
