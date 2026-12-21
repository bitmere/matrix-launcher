package com.matrix.launcher

import org.junit.Assert.assertEquals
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
            "Gathering artwork…",
            friendlySearchStatus("Resolving posters for 12 recommendations…", isAi = true)
        )
        assertEquals(
            "Loading artwork… (5/12)",
            friendlySearchStatus("Resolving posters (5/12 titles)…", isAi = true)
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
        assertEquals(2, searchStageIndex("Live facts retrieved. Generating recommendations…"))
        assertEquals(3, searchStageIndex("Resolving posters (5/12 titles)…"))
    }
}
