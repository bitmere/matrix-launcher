package com.matrix.launcher

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WallpaperHoldCacheTest {
    @Test fun rejectsCachedFrameWhenSamePathStampChanges() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File(context.cacheDir, "wallpaper-stamp-test.jpg")
        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        val stampA = requireNotNull(WallpaperHoldCache.stamp(file.absolutePath))
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            WallpaperHoldCache.save(context, file.absolutePath, bitmap, stampA)
            val hit = WallpaperHoldCache.load(context, file.absolutePath, stampA)
            assertNotNull(hit)
            hit?.recycle()

            file.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7))
            val stampB = requireNotNull(WallpaperHoldCache.stamp(file.absolutePath))
            assertNull(WallpaperHoldCache.load(context, file.absolutePath, stampB))
        } finally {
            bitmap.recycle()
            file.delete()
        }
    }

    @Test fun matchesSourceTracksWallpaperIdentityAndGenerationAcrossParkAndClear() {
        val source = MatrixGlassSource()
        val first = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        try {
            source.publishDecoded(first, identity = "/tmp/old.jpg", generation = 1L)
            assertTrue(source.matchesSource("/tmp/old.jpg", 1L))
            assertFalse(source.matchesSource("/tmp/new.jpg", 1L))
            assertFalse(source.matchesSource("/tmp/old.jpg", 2L))

            source.parkHeldWallpaper()
            assertSame(first, source.decoded)
            assertTrue(source.matchesSource("/tmp/old.jpg", 1L))
            assertFalse(source.matchesSource("/tmp/new.jpg", 2L))

            source.clear()
            assertNull(source.decoded)
            assertFalse(source.matchesSource("/tmp/old.jpg", 1L))
        } finally {
            first.recycle()
        }
    }

    @Test fun savesAndRestoresFrostAndBoundsAndInvalidatesOnKeyChange() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File(context.cacheDir, "wallpaper-frost-test.jpg")
        file.writeBytes(byteArrayOf(9, 8, 7, 6))
        val stamp = requireNotNull(WallpaperHoldCache.stamp(file.absolutePath))
        val key = GlassSourceKey(
            identity = file.absolutePath,
            generation = 1L,
            width = 16,
            height = 9,
            displayWidth = 1920,
            displayHeight = 1080,
            density = 2f,
            crop = GlassCrop(),
            radiusDp = 12f,
            theme = 0xff000000.toInt(),
            dim = GlassDim(),
        )
        val blur = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
        val bounds = HomeWallpaperBounds.fromRaw(
            columns = 2,
            rows = 1,
            darkest = intArrayOf(0xff101010.toInt(), 0xff202020.toInt()),
            brightest = intArrayOf(0xff808080.toInt(), 0xff909090.toInt()),
        )
        val analysis = WallpaperAnalysis(tint = 0xff336699.toInt(), luminance = 0.42)
        try {
            WallpaperHoldCache.saveFrost(context, key, stamp, blur, analysis, bounds)
            val restored = WallpaperHoldCache.loadFrost(context, key, stamp)
            assertNotNull(restored)
            assertTrue(restored?.analysis == analysis)
            assertTrue(restored?.bounds?.darkest.contentEquals(bounds.darkest))
            assertTrue(restored?.bounds?.brightest.contentEquals(bounds.brightest))
            restored?.blur?.recycle()

            val differentKey = key.copy(radiusDp = 20f)
            assertNull(WallpaperHoldCache.loadFrost(context, differentKey, stamp))
        } finally {
            blur.recycle()
            file.delete()
        }
    }
}
