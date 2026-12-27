package com.matrix.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

@Composable
internal fun MatrixList(
    data: Pair<MediaRow, Boolean>?,
    error: String,
    page: Int,
    windowWidth: androidx.compose.ui.unit.Dp,
    columns: Int,
    repository: ComposeHomeRepository,
    back: () -> Unit,
    home: () -> Unit,
    next: () -> Unit,
    resetToken: Int,
    atFirst: (Boolean) -> Unit,
    destination: String = "",
    togglePin: ((String) -> Unit)? = null,
    previous: (() -> Unit)? = null,
    retry: (() -> Unit)? = null,
    open: (MediaCard) -> Unit,
) {
    val initial = remember { FocusRequester() }
    val grid = rememberLazyGridState()
    var focusedCard by rememberSaveable(page, resetToken) { mutableStateOf<String?>(null) }
    val cards = data?.first?.cards.orEmpty()
    val ids = remember(cards) { cards.map { it.id } }
    val resultsVisible = matrixResultsVisible(cards.size, data == null, error)
    val errorHasRetry = error.isNotBlank() && retry != null
    val previousPage = previous?.takeIf { page > 1 }
    val nextPage = next.takeIf { data?.second == true }
    val canPage = previousPage != null || nextPage != null
    val emptyPageHasControls = data != null && cards.isEmpty() && error.isBlank() && canPage
    val restoreIndex = remember(page, resetToken, ids) { matrixRestoreIndex(ids, focusedCard) }
    val restoreId = ids.getOrNull(restoreIndex)
    val listId = if (destination.startsWith("simkl-list:")) destination.removePrefix("simkl-list:") else null
    val pinned = listId != null && listId in repository.prefs.getStringSet(MatrixPrefs.SIMKL_PINS, emptySet()).orEmpty()
    Column {
        MatrixPageHeader((data?.first?.title ?: "SIMKL list") + " · Page $page", back,
            if (!resultsVisible && !errorHasRetry && !emptyPageHasControls) initial else null, if (page > 1) "Page one" else "Back") {
            if (listId != null && togglePin != null) {
                MatrixButton(onClick = { togglePin(listId) }, role = if (pinned) MatrixControlRole.Commit else MatrixControlRole.Secondary) {
                    Text(if (pinned) "On Home" else "Add to Home")
                }
            }
            MatrixButton(onClick = home, role = MatrixControlRole.Secondary) { Text("Go to Home") }
        }
        when {
            error.isNotBlank() -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MatrixLoadState(error)
                if (retry != null) {
                    MatrixButton(onClick = retry, modifier = Modifier.focusRequester(initial), role = MatrixControlRole.Action) {
                        Text("Retry")
                    }
                }
            }
            data == null -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Loading your list…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ShimmerCardGrid(
                    columns = columns,
                    count = columns * 2,
                    aspectRatio = 2f / 3f,
                    captionBar = true,
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                    modifier = Modifier.weight(1f),
                )
            }
            cards.isEmpty() -> {
                MatrixLoadState(if (canPage) "No playable titles on this page." else "No titles in this list yet. Use Back to choose another list.")
                if (canPage) MatrixListPageControls(previousPage, nextPage, initial)
            }
            else -> {
                val pageSummary = buildString {
                    append("Page $page · ${cards.size} ${if (cards.size == 1) "title" else "titles"}")
                    if (data.second) append(" · More pages available")
                }
                Text(
                    text = pageSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                MatrixMediaGrid(data.first.cards, windowWidth, columns, grid, restoreId, initial,
                    { index, card -> focusedCard = card.id; atFirst(index == 0) }, open, Modifier.weight(1f)) {
                    if (canPage) {
                        item(key = "page-controls", contentType = "action", span = { GridItemSpan(maxLineSpan) }) {
                            MatrixListPageControls(previousPage, nextPage)
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(page, resetToken, ids, resultsVisible, emptyPageHasControls, error) {
        if (resultsVisible && restoreId != null) grid.revealCard(restoreIndex, restoreId)
        withFrameNanos { }
        initial.requestFocus()
    }
}

@Composable
private fun MatrixListPageControls(previous: (() -> Unit)?, next: (() -> Unit)?, initial: FocusRequester? = null) {
    val first = if (initial != null) Modifier.focusRequester(initial) else Modifier
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (previous != null) MatrixButton(onClick = previous, modifier = first, role = MatrixControlRole.Secondary) { Text("Previous page") }
        if (next != null) MatrixButton(onClick = next, modifier = if (previous == null) first else Modifier,
            role = MatrixControlRole.Secondary) { Text("Next page") }
    }
}
