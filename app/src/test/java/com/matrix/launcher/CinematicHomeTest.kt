package com.matrix.launcher

import org.junit.Assert.*
import org.junit.Test

class CinematicHomeTest {
    private val movie = MediaCard("one", "Movie", "https://example.org/cover", "play")

    @Test fun neverStretchPortraitOrLoadLocalFileFromChannel() {
        assertTrue(movie.copy(backdrop = "file:///private").artCandidates().isEmpty())
        assertEquals(listOf("content://provider/wide"), movie.copy(backdrop = "content://provider/wide").artCandidates())
        assertEquals(listOf(movie.image), movie.copy(portrait = false, backdrop = movie.image).artCandidates())
    }

    @Test fun noInventedRatingsOrInvalidProgress() {
        assertEquals("", movie.copy(position = 1).heroDetails())
        assertEquals("2025 · 8/10 · 100% watched", movie.copy(metadata = "2025 · 8/10", position = 105, duration = 100).heroDetails())
    }

    @Test fun olderDevicesKeepCachedFrostAndLowMemoryStaysSolid() {
        for (api in 26..30) {
            val normal = MatrixCapabilities.decide(false, false, api)
            assertNull(toolbarWarpBackend(normal.material, api))
            assertEquals(HeaderTreatment.FROST, homeFrostTreatment(normal.material, true))
            assertEquals(HeaderTreatment.SOLID, homeFrostTreatment(MatrixCapabilities.decide(false, true, api).material, true))
        }
    }
}
