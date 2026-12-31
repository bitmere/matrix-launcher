package com.matrix.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-television-mdpi")
class SearchLayoutAuditTest {
    @get:Rule val compose = createComposeRule()

    private val cards = listOf(
        MediaCard("1", "Mahanati", "", "link", portrait = true, metadata = "2018 · IMDb 8.5", mediaType = "Movie", summary = "Why: Nayanthara biographical film"),
        MediaCard("2", "Aramm", "", "link", portrait = true, metadata = "2017 · IMDb 7.6", mediaType = "Movie", summary = "Why: rural drama"),
        MediaCard("3", "Kolamavu Kokila", "", "link", portrait = true, metadata = "2018 · IMDb 7.2", mediaType = "Movie", summary = "Why: crime comedy"),
        MediaCard("4", "Junga", "", "link", portrait = true, metadata = "2018 · IMDb 5.4", mediaType = "Movie", summary = "Why: action"),
        MediaCard("5", "Godfather", "", "link", portrait = true, metadata = "2022 · IMDb 5.6", mediaType = "Movie", summary = "Why: political drama"),
    )

    @Test fun aiSearchPanelShowsPosterTitleYearAndReason() {
        compose.setContent {
            MatrixTvTheme {
                Box(Modifier.size(960.dp, 540.dp)) {
                    MatrixPanel(wide = true, page = "search") {
                        Column(Modifier.fillMaxSize()) {
                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                MatrixIconButton(R.drawable.ic_matrix_back, "Back", {}, compact = true)
                                MatrixTextEntry(
                                    "Search · AI Discovery", "Nayanthara latest movie", {}, remember { FocusRequester() },
                                    Modifier.weight(1f), showLabel = false, compact = true, next = {},
                                )
                                MatrixIconButton(R.drawable.ic_search, "Submit search", {}, compact = true)
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                MatrixButton(onClick = {}, role = MatrixControlRole.Secondary) { Text("All") }
                                MatrixButton(onClick = {}, role = MatrixControlRole.Commit) { Text("AI Discovery") }
                            }
                            MatrixSearchResultsHeading(
                                "10 titles found · deepseek-v4.1-flash (Neuralwatt)",
                                "I researched Nayanthara's 2025-2026 slate, including her Telugu comeback and high-profile 2026 films like Toxic and M.",
                            )
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                MatrixMediaGrid(
                                    cards, 960.dp, 5, rememberLazyGridState(), null, remember { FocusRequester() },
                                    { _, _ -> }, {}, Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }
        val poster = compose.onAllNodesWithTag("media-poster", useUnmergedTree = true)[0].getUnclippedBoundsInRoot()
        val title = compose.onNodeWithText("Mahanati", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val meta = compose.onNodeWithText("2018 · IMDb 8.5", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val reason = compose.onNodeWithText("Why: Nayanthara biographical film", useUnmergedTree = true).getUnclippedBoundsInRoot()
        println("AUDIT poster=${poster.right - poster.left}x${poster.bottom - poster.top} title=${title.bottom} meta=${meta.top}-${meta.bottom} reason=${reason.top}-${reason.bottom}")
        assertTrue("poster width ${poster.right - poster.left}", (poster.right - poster.left) >= 90.dp)
        assertTrue("poster height ${poster.bottom - poster.top}", (poster.bottom - poster.top) >= 140.dp)
        assertTrue("title width ${title.right - title.left}", (title.right - title.left) >= 80.dp)
        assertTrue("year clipped, bottom ${meta.bottom}", meta.bottom <= 530.dp && meta.top > 0.dp)
        assertTrue("reason clipped, bottom ${reason.bottom}", reason.bottom <= 530.dp && reason.top > 0.dp)
    }
}
