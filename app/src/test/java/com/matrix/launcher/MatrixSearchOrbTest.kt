package com.matrix.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatrixSearchOrbTest {
    @Test fun friendlySearchStatusReplacesTechnicalMcpJargon() {
        assertEquals(
            "Thinking…",
            friendlySearchStatus("Consulting gemini-2.5-flash (Google Gemini) with in-app MCP tools…", isAi = true)
        )
        assertEquals(
            "Checking live details…",
            friendlySearchStatus("Executing 2 in-app MCP tool(s) in parallel…", isAi = true)
        )
        assertEquals(
            "Searching the web…",
            friendlySearchStatus("Gemini searched live web: \"best sci-fi 2026\"…", isAi = true)
        )
        assertEquals(
            "Checking your TV apps…",
            friendlySearchStatus("AI inspecting TV platform context…", isAi = true)
        )
        assertEquals(
            "Checking where to stream…",
            friendlySearchStatus("Gemini checking stream availability: \"Dune\"…", isAi = true)
        )
        assertEquals(
            "Curating picks for you…",
            friendlySearchStatus("Live facts retrieved. Generating recommendations with Gemini (gemini-2.5-flash)…", isAi = true)
        )
        assertEquals(
            "Curating picks for you…",
            friendlySearchStatus("Streaming picks · 4/12 titles…", isAi = true)
        )
        assertEquals(
            "Gathering artwork…",
            friendlySearchStatus("Resolving posters for 12 recommendations…", isAi = true)
        )
        assertEquals(
            "Loading artwork… (5/12)",
            friendlySearchStatus("Resolving posters (5/12 · 5 found)…", isAi = true)
        )
        assertEquals(
            "Searching catalog…",
            friendlySearchStatus("Searching Cinemeta catalog…", isAi = false)
        )
    }

    @Test fun searchStageIndexTracksFourDiscoveryPhases() {
        assertEquals(0, searchStageIndex("Consulting gemini-2.5-flash…"))
        assertEquals(1, searchStageIndex("Executing 2 in-app MCP tool(s) in parallel…"))
        assertEquals(1, searchStageIndex("AI searched live web: \"movies\"…"))
        assertEquals(1, searchStageIndex("✓ Catalog checked: \"Dune\" (found)"))
        assertEquals(2, searchStageIndex("Live facts retrieved. Generating recommendations…"))
        assertEquals(2, searchStageIndex("Streaming picks · 6/12 titles…"))
        assertEquals(3, searchStageIndex("Resolving posters (5/12 · 4 found)…"))
    }

    @Test fun appendStreamStepUpdatesCountersInPlaceAndBoundsSize() {
        val steps = mutableListOf<String>()
        appendStreamStep(steps, "Query: \"sci-fi\"")
        appendStreamStep(steps, "Resolving posters (1/12 · 1 found)…")
        appendStreamStep(steps, "Resolving posters (2/12 · 2 found)…")
        assertEquals(2, steps.size)
        assertEquals("Resolving posters (2/12 · 2 found)…", steps.last())

        appendStreamStep(steps, "Streaming picks · 1/12 titles…")
        appendStreamStep(steps, "Streaming picks · 4/12 titles…")
        assertEquals(3, steps.size)
        assertEquals("Streaming picks · 4/12 titles…", steps.last())

        repeat(30) { appendStreamStep(steps, "Step $it", maxEntries = 24) }
        assertEquals(24, steps.size)
        assertEquals("Step 29", steps.last())
    }

    @Test fun formatStreamStepKeepsSpecificDetailsWhileRemovingJargon() {
        assertEquals(
            "Executing 2 tools in parallel…",
            formatStreamStep("Executing 2 in-app MCP tool(s) in parallel…")
        )
        assertTrue(formatStreamStep("Gemini searched live web: \"best 2026 sci-fi\"…").contains("best 2026 sci-fi"))
    }

    @Test fun parseSseTextEmitsEventsAndStopsAtDone() {
        val received = mutableListOf<String>()
        val raw = """
            : keep-alive

            data: {"choices":[{"delta":{"content":"hel"}}]}

            data: {"choices":[{"delta":{"content":"lo"}}]}

            data: [DONE]

            data: {"choices":[{"delta":{"content":"ignored"}}]}
        """.trimIndent()
        parseSseText(raw) { obj ->
            received.add(obj.getJSONArray("choices").getJSONObject(0).getJSONObject("delta").getString("content"))
        }
        assertEquals(listOf("hel", "lo"), received)
    }

    @Test fun validPosterUrlRejectsNullLiteralsAndUpgradesHttp() {
        assertEquals("", CinemetaClient.validPosterUrl(""))
        assertEquals("", CinemetaClient.validPosterUrl("null"))
        assertEquals("", CinemetaClient.validPosterUrl("NULL"))
        assertEquals("", CinemetaClient.validPosterUrl("/relative/path.jpg"))
        assertEquals("https://images.metahub.space/poster/medium/tt0133093/img.jpg",
            CinemetaClient.validPosterUrl("http://images.metahub.space/poster/medium/tt0133093/img.jpg"))
        assertEquals("https://image.tmdb.org/t/p/w342/abc.jpg",
            CinemetaClient.validPosterUrl("https://image.tmdb.org/t/p/w342/abc.jpg"))
    }

    @Test fun streamedToolNamesIgnoreRepeatedFullDeltas() {
        assertEquals("web_search", mergeStreamedToolName("", "web_search"))
        assertEquals("web_search", mergeStreamedToolName("web_search", "web_search"))
        assertEquals("web_search", mergeStreamedToolName("web_", "web_search"))
        assertEquals("web_search", mergeStreamedToolName("web", "_search"))
    }

    @Test fun mergePosterFallbackBorrowsMissingPosterAndRating() {
        val primary = MediaCard("tmdb:1", "Film", "", "matrix-title://meta/movie/tmdb:1",
            "matrix", true, 0, 0, "2024", "Movie", "Why: great")
        val fallback = MediaCard("ai:tt1234567", "Film", "https://images.metahub.space/poster/medium/tt1234567/img.jpg",
            "matrix-title://meta/movie/tt1234567", "matrix", true, 0, 0, "2024 · IMDb 8.4", "AI Pick", "Why: great", "simkl:99")
        val merged = mergePosterFallback(primary, fallback)
        assertEquals("https://images.metahub.space/poster/medium/tt1234567/img.jpg", merged.image)
        assertEquals("2024 · IMDb 8.4", merged.metadata)
        assertEquals("simkl:99", merged.simklReference)
        assertEquals("tmdb:1", merged.id)
    }
}
