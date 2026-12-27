package com.matrix.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CustomWallpapersTest {
    @Test fun validatesHttpsUrlsAndExtractsRssImages() {
        assertTrue(CustomWallpapers.isSafeHttpsUrl("https://images.example.org/4k/sunset.jpg"))
        assertFalse(CustomWallpapers.isSafeHttpsUrl("http://images.example.org/sunset.jpg"))
        assertFalse(CustomWallpapers.isSafeHttpsUrl("file:///sdcard/a.jpg"))
        assertFalse(CustomWallpapers.isSafeHttpsUrl("https://user:pass@images.example.org/a.jpg"))

        val rss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <item>
                  <enclosure url="https://cdn.example.org/wall1.jpg" type="image/jpeg"/>
                  <media:content url="https://cdn.example.org/wall2.webp" type="image/webp"/>
                  <description>&lt;img src="https://cdn.example.org/wall3.png"/&gt; &lt;img src="http://insecure.example.org/bad.jpg"/&gt;</description>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val found = CustomWallpapers.extractRssImageUrls(rss, limit = 10)
        assertEquals(
            listOf(
                "https://cdn.example.org/wall1.jpg",
                "https://cdn.example.org/wall2.webp",
                "https://cdn.example.org/wall3.png",
            ),
            found,
        )
    }

    @Test fun parsesWallhavenUnsplashAndPexelsApiResponses() {
        val wh = """{"data":[{"path":"https://w.wallhaven.cc/full/aa/wallhaven-aa1234.jpg"},{"path":"http://bad/x.jpg"}]}"""
        assertEquals(listOf("https://w.wallhaven.cc/full/aa/wallhaven-aa1234.jpg"), CustomWallpapers.parseWallhavenUrls(wh))

        val unsplash = """[{"urls":{"raw":"https://images.unsplash.com/photo-1?ixid=abc"}}]"""
        val unsplashUrls = CustomWallpapers.parseUnsplashUrls(unsplash)
        assertEquals(1, unsplashUrls.size)
        assertTrue(unsplashUrls[0].startsWith("https://images.unsplash.com/photo-1"))

        val pexels = """{"photos":[{"src":{"large2x":"https://images.pexels.com/photos/1/pexels-photo-1.jpeg"}}]}"""
        assertEquals(listOf("https://images.pexels.com/photos/1/pexels-photo-1.jpeg"), CustomWallpapers.parsePexelsUrls(pexels))
    }
}
