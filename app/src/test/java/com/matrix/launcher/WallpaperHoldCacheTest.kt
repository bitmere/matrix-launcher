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
}
