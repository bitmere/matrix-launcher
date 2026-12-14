package com.matrix.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationPerformanceTest {
    private val first = MediaCard("1", "First", "https://example.org/one.jpg", "")
    private val second = MediaCard("2", "Second", "content://tv/two", "")
    private val rows = listOf(MediaRow("a", "A", listOf(first)), MediaRow("b", "B", listOf(second)))

    @Test fun restoreCardsByStableIdWithFallbackForMissingItems() {
        val cards = listOf(first, second)
        assertEquals(1, cards.restoreCardIndex(second.id))
        assertEquals(0, cards.reversed().restoreCardIndex(second.id))
        assertEquals(0, cards.restoreCardIndex(null))
        assertEquals(0, cards.restoreCardIndex("removed"))
        assertEquals(0, emptyList<MediaCard>().restoreCardIndex(second.id))
    }

    @Test fun warmOnlyTheFirstCardBeyondTheViewport() {
        for (favorites in 0..1) {
            assertNull(nextPoster(rows, favorites - 1, favorites))
            assertEquals(first, nextPoster(rows, favorites, favorites))
            assertEquals(second, nextPoster(rows, favorites + 1, favorites))
            assertNull(nextPoster(rows, favorites + 2, favorites))
        }
    }

    @Test fun skipEmptyRowsActionsAndUnsupportedSources() {
        for (cards in listOf(emptyList(), listOf(first.copy(link = "simkl-list:movies")),
            listOf(first.copy(image = "file:///private")), listOf(first.copy(image = ""), second))) {
            assertNull(nextPoster(listOf(MediaRow("a", "A", cards)), 0, 0))
        }
    }
}
