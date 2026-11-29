package com.matrix.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class ComposeRevealPolicyTest {
    @Test fun repeatBackpressureOnlyAppliesToHeldKeysDuringScroll() {
        assertTrue(ComposeRevealPolicy.deferRepeat(3, true))
        assertEquals(false, ComposeRevealPolicy.deferRepeat(0, true))
        assertEquals(false, ComposeRevealPolicy.deferRepeat(3, false))
    }
    @org.junit.Test fun focusReservesRoomForTheOutlineAtBothEdges() {
        org.junit.Assert.assertEquals(-6f, ComposeRevealPolicy.distance(2f, 100f, 500f, 8f), 0f)
        org.junit.Assert.assertEquals(6f, ComposeRevealPolicy.distance(398f, 100f, 500f, 8f), 0f)
        org.junit.Assert.assertEquals(0f, ComposeRevealPolicy.distance(20f, 100f, 500f, 8f), 0f)
    }
    @org.junit.Test fun oversizedTargetsStayAlignedWithoutAlternatingEdges() {
        org.junit.Assert.assertEquals(0f, ComposeRevealPolicy.distance(0f, 600f, 500f, 8f), 0f)
        org.junit.Assert.assertEquals(-20f, ComposeRevealPolicy.distance(-20f, 600f, 500f, 8f), 0f)
    }
    @Test fun visibleFavoriteKeepsHeaderAndClippedEdgesMoveOnlyAsFarAsNeeded() {
        assertEquals(0f, ComposeRevealPolicy.distance(300f, 160f, 540f), 0f)
        assertEquals(120f, ComposeRevealPolicy.distance(500f, 160f, 540f), 0f)
        assertEquals(-24f, ComposeRevealPolicy.distance(-24f, 160f, 540f), 0f)
        assertEquals(0f, ComposeRevealPolicy.distance(0f, 160f, 0f), 0f)
    }
    @Test fun verticalPageRevealKeepsFocusedContentOutsideTheSoftFade() {
        val fade = MatrixLayout.edgeFade.value
        val safe = fade + MatrixLayout.focusInset.value
        val movement = ComposeRevealPolicy.distance(398f, 100f, 500f, safe)
        assertTrue(398f - movement + 100f <= 500f - fade - MatrixLayout.focusInset.value)
    }

    @Test fun homeKeepsThePreferredArtworkSizeWhenTheCompleteCaptionFits() {
        assertEquals(160, HomePosterLayout.artworkWidth(160, 2f / 3f,
            safeHeight = 380, titleHeight = 60, captionHeight = 118, minimumFrame = 32))
    }

    @Test fun compactHomeFitsArtworkAndTheCompleteCaptionInsideBothRevealInsets() {
        val aspect = 2f / 3f
        val viewport = 300
        val inset = 8
        val caption = 118
        val width = HomePosterLayout.artworkWidth(160, aspect, viewport - 2 * inset, 60, caption, 32)
        val extent = (width / aspect).roundToInt() + caption
        assertTrue(width < 160)
        assertTrue(extent <= viewport - 2 * inset)
        val offset = 180f
        val move = ComposeRevealPolicy.distance(offset, extent.toFloat(), viewport.toFloat(), inset.toFloat())
        assertTrue(offset - move >= inset)
        assertTrue(offset - move + extent <= viewport - inset)
    }

    @Test fun veryShortHomePrioritizesBothTitleLinesAndKeepsTheFullCaptionMeasured() {
        val aspect = 2f / 3f
        val width = HomePosterLayout.artworkWidth(160, aspect, 135, 60, 118, 32)
        assertTrue((width / aspect).roundToInt() + 60 <= 135)
        assertTrue((width / aspect).roundToInt() + 118 > 135)
    }
}
