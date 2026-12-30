package com.matrix.launcher

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class ComposeRevealPolicyTest {
    @Test fun repeatBackpressureOnlyAppliesToHeldKeysDuringScroll() {
        assertTrue(ComposeRevealPolicy.deferRepeat(3, true))
        assertTrue(ComposeRevealPolicy.deferRepeat(1, scrolling = false, movingFocus = true))
        assertEquals(false, ComposeRevealPolicy.deferRepeat(0, scrolling = true, movingFocus = true))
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

    @Test fun favoritesAnchorKeepsPlaybackOnlyWhenTheWholeFavoritesGroupFitsWithIt() {
        assertEquals(null, HomePosterLayout.favoritesAnchor(200, 12, 0, 60))
        assertEquals(null, HomePosterLayout.favoritesAnchor(151, 12, 140, 60))
        assertEquals(1, HomePosterLayout.favoritesAnchor(152, 12, 140, 60))
        assertEquals(1, HomePosterLayout.favoritesAnchor(211, 12, 140, 60))
        assertEquals(0, HomePosterLayout.favoritesAnchor(212, 12, 140, 60))
        assertEquals(0, HomePosterLayout.favoritesAnchor(152, 12, 140, 0))
    }

    @Test fun previewAdmitsTheMinimumFrameAndMeasuredCaptionAtTheSameBoundaryAsTheCard() {
        val inset = 8
        val scale = 1.015f
        val measuredCaption = 52
        val minimumFrame = 21
        assertEquals(null, HomePosterLayout.previewHeight(90, inset, measuredCaption, minimumFrame, scale))
        assertEquals(91, HomePosterLayout.previewHeight(91, inset, measuredCaption, minimumFrame, scale))
        assertEquals(116, HomePosterLayout.previewHeight(116, inset, measuredCaption, minimumFrame, scale))
        assertEquals(null, HomePosterLayout.previewHeight(116, inset, 80, minimumFrame, scale))
        val safe = HomePosterLayout.safeHeight(116, inset, scale)
        val aspect = 16f / 9f
        val width = HomePosterLayout.artworkWidth(160, aspect, safe, measuredCaption, measuredCaption, minimumFrame)
        assertTrue((width / aspect).roundToInt() + measuredCaption <= safe)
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

    @Test fun heroTopAndBottomSpacePushRowOneBelowFoldOnStandardAndTallViewports() {
        val standardTop = HomePosterLayout.heroTopSpace(
            viewportHeight = 422.dp,
            favoritesHeight = 195.dp,
            playbackHeight = 0.dp,
            bottomGap = 32.dp,
            minHeroGap = 32.dp,
            maxHeroGap = 260.dp,
        )
        val standardBottom = HomePosterLayout.heroBottomSpace(422.dp, standardTop, 195.dp, 0.dp, 32.dp)
        assertEquals(195f, standardTop.value, 0f)
        assertEquals(32f, standardBottom.value, 0f)
        assertEquals(422f, (standardTop + 195.dp + standardBottom).value, 0f)

        val playbackTop = HomePosterLayout.heroTopSpace(
            viewportHeight = 422.dp,
            favoritesHeight = 195.dp,
            playbackHeight = 140.dp,
            bottomGap = 32.dp,
            minHeroGap = 32.dp,
            maxHeroGap = 260.dp,
        )
        val playbackBottom = HomePosterLayout.heroBottomSpace(422.dp, playbackTop, 195.dp, 140.dp, 32.dp)
        assertEquals(55f, playbackTop.value, 0f)
        assertEquals(32f, playbackBottom.value, 0f)
        assertEquals(422f, (playbackTop + 140.dp + 195.dp + playbackBottom).value, 0f)

        val tallTop = HomePosterLayout.heroTopSpace(
            viewportHeight = 800.dp,
            favoritesHeight = 195.dp,
            playbackHeight = 0.dp,
            bottomGap = 32.dp,
            minHeroGap = 32.dp,
            maxHeroGap = 260.dp,
        )
        val tallBottom = HomePosterLayout.heroBottomSpace(800.dp, tallTop, 195.dp, 0.dp, 32.dp)
        assertEquals(260f, tallTop.value, 0f)
        assertEquals(345f, tallBottom.value, 0f)
        assertEquals(800f, (tallTop + 195.dp + tallBottom).value, 0f)

        val compactTop = HomePosterLayout.heroTopSpace(
            viewportHeight = 320.dp,
            favoritesHeight = 195.dp,
            playbackHeight = 140.dp,
            bottomGap = 32.dp,
            minHeroGap = 32.dp,
            maxHeroGap = 260.dp,
        )
        val compactBottom = HomePosterLayout.heroBottomSpace(320.dp, compactTop, 195.dp, 140.dp, 32.dp)
        assertEquals(32f, compactTop.value, 0f)
        assertEquals(32f, compactBottom.value, 0f)
    }

    @Test fun rowSafeViewportBudgetsThreeColumnPortraitRowsWithoutClippingBottomCaptions() {
        val viewport = 422
        val heading = 70
        val rowInset = 8
        val scale = 1.015f
        val caption = 118
        val safeViewport = HomePosterLayout.rowSafeViewport(viewport.dp, heading.dp)
        assertEquals(352f, safeViewport.value, 0f)
        assertEquals(1f, HomePosterLayout.rowSafeViewport(40.dp, 70.dp).value, 0f)
        assertEquals(422f, HomePosterLayout.rowSafeViewport(422.dp, (-10).dp).value, 0f)

        val safe = HomePosterLayout.safeHeight(safeViewport.value.roundToInt(), rowInset, scale)
        val aspect = 2f / 3f
        val width = HomePosterLayout.artworkWidth(168, aspect, safe, titleHeight = 48, captionHeight = caption, minimumFrame = 32)
        val cardHeight = (width / aspect).roundToInt() + caption
        assertTrue(heading + rowInset * 2 + cardHeight <= viewport)
    }

    @Test fun contentRowDistanceTopAlignsRowsAndKeepsAlignedRowsStationary() {
        assertEquals(422f, ComposeRevealPolicy.contentRowDistance(422f, 360f, 422f), 0f)
        assertEquals(-360f, ComposeRevealPolicy.contentRowDistance(-360f, 360f, 422f), 0f)
        assertEquals(120f, ComposeRevealPolicy.contentRowDistance(120f, 500f, 422f), 0f)
        assertEquals(0f, ComposeRevealPolicy.contentRowDistance(0f, 360f, 422f), 0f)
        assertEquals(0f, ComposeRevealPolicy.contentRowDistance(40f, 0f, 422f), 0f)
        assertEquals(0f, ComposeRevealPolicy.contentRowDistance(40f, 360f, 0f), 0f)
    }
}
