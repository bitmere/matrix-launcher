package com.matrix.launcher

import com.matrix.launcher.core.MediaLinks
import org.junit.Assert.*
import org.junit.Test

class CinematicHomeTest {
    private val movie = MediaCard("one", "Movie", "https://example.org/cover", "play")

    @Test fun neverStretchPortraitOrLoadLocalFileFromChannel() {
        assertTrue(movie.copy(backdrop = "file:///private").artCandidates().isEmpty())
        assertEquals(listOf("content://provider/wide"), movie.copy(backdrop = "content://provider/wide").artCandidates())
        assertEquals(listOf(movie.image), movie.copy(portrait = false, backdrop = movie.image).artCandidates())
    }

    @Test fun resolvesCinemetaIdentityFromLinkOrId() {
        val fromLink = movie.copy(link = MediaLinks.title("series", "tt0944947"))
        assertEquals("series" to "tt0944947", fromLink.cinemetaIdentity())
        assertEquals("https://images.metahub.space/background/medium/tt0944947/img", cinemetaBackdropUrl("tt0944947"))

        val fromId = movie.copy(id = "cinemeta:tt0133093", mediaType = "Movie")
        assertEquals("movie" to "tt0133093", fromId.cinemetaIdentity())

        val tmdbOnly = movie.copy(link = MediaLinks.title("movie", "tmdb:603"), mediaType = "Movie", metadata = "1999\nIMDb 8.7")
        assertNull(tmdbOnly.cinemetaIdentity())
        assertEquals("movie", tmdbOnly.cinemetaType())
        assertEquals("1999", tmdbOnly.cinemetaYear())
        assertEquals("", cinemetaBackdropUrl("tmdb:603"))
    }

    @Test fun noInventedRatingsOrInvalidProgress() {
        assertEquals("", movie.copy(position = 1).heroDetails())
        assertEquals("2025 · 8/10 · 100% watched", movie.copy(metadata = "2025 · 8/10", position = 105, duration = 100).heroDetails())
    }

    @Test fun olderDevicesGetCpuWarpAndFrostWhileLowMemoryStaysSolid() {
        for (api in 26..30) {
            val normal = MatrixCapabilities.decide(false, false, api)
            assertEquals(ToolbarWarpBackend.CPU, toolbarWarpBackend(normal.material, api))
            assertEquals(HeaderTreatment.FROST, homeFrostTreatment(normal.material, true))
            val lowRam = MatrixCapabilities.decide(false, true, api)
            assertNull(toolbarWarpBackend(lowRam.material, api))
            assertEquals(HeaderTreatment.SOLID, homeFrostTreatment(lowRam.material, true))
        }
    }
}
