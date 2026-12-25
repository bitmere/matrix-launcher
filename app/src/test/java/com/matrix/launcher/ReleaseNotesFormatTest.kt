package com.matrix.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesFormatTest {
    @Test fun changelogBulletsDropMarkdownMarkersAndKeepBoldTitles() {
        val notes = """
            - **Uniform media cards**: Search uses the Card size setting.
            - **All sources**: Search opens on All.

            SHA-256: 9a025c7d257cd6bbeb1e1c463c5a9390768f91376fe9d6f7df423fce2c7a4c02
            Android-Version-Code: 218
        """.trimIndent()
        val blocks = parseReleaseNotes(notes)
        assertEquals(2, blocks.size)
        assertTrue(blocks.all { it.bullet })
        assertEquals("Uniform media cards", blocks[0].spans.first().text)
        assertTrue(blocks[0].spans.first().bold)
        assertEquals(": Search uses the Card size setting.", blocks[0].spans[1].text)
        assertFalse(blocks[0].spans[1].bold)
        assertTrue(blocks.none { block -> block.spans.any { it.text.contains("**") || it.text.contains("SHA-256") } })
    }

    @Test fun plainNotesStayPlain() {
        val blocks = parseReleaseNotes("Reviewed notes")
        assertEquals(1, blocks.size)
        assertFalse(blocks[0].bullet)
        assertEquals(listOf(ReleaseNoteSpan("Reviewed notes", bold = false)), blocks[0].spans)
    }

    @Test fun unclosedBoldMarkersStayVisible() {
        val spans = parseReleaseNoteSpans("Broken **title")
        assertEquals(listOf(ReleaseNoteSpan("Broken **title", bold = false)), spans)
    }
}
