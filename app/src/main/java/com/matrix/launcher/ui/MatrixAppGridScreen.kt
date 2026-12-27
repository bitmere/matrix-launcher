@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.matrix.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.matrix.launcher.core.HomeCardSizing

@Composable
internal fun MatrixAppGrid(page: String, snapshot: HomeSnapshot, repository: ComposeHomeRepository, refresh: (Boolean) -> Unit,
                          back: () -> Unit, reorder: (List<String>) -> Unit, hold: (LaunchApp) -> Unit, open: (LaunchApp) -> Unit) {
    // A cancelled picker must start from persisted choices on the next visit, not a saved old draft.
    var selectedIds by rememberSaveable(page, snapshot.apps.isEmpty()) { mutableStateOf<List<String>>(ArrayList(if (page == "sources") repository.prefs.getStringSet("sources", emptySet()).orEmpty() else snapshot.favorites)) }
    var syncedFavorites by rememberSaveable(page) { mutableStateOf<List<String>>(ArrayList(snapshot.favorites)) }
    LaunchedEffect(page, snapshot.favorites) {
        if (page == "favorites" && snapshot.favorites != syncedFavorites) {
            selectedIds = ArrayList(snapshot.favorites)
            syncedFavorites = ArrayList(snapshot.favorites)
        }
    }
    val selected = remember(selectedIds) { selectedIds.toSet() }
    val first = remember { FocusRequester() }
    var focusedApp by rememberSaveable(page) { mutableStateOf<String?>(null) }
    val ids = remember(snapshot.apps) { snapshot.apps.map { it.id } }
    val restoreIndex = remember(page, ids) { matrixRestoreIndex(ids, focusedApp) }
    val restoreId = ids.getOrNull(restoreIndex)
    val inspection = LocalMatrixUiInspection.current
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .5f) }
    val grid = rememberLazyGridState()
    var publishedCounts by remember(page) { mutableStateOf<Map<String, Int>?>(null) }
    var countsChecked by remember(page) { mutableStateOf(false) }
    LaunchedEffect(page) {
        if (page == "sources") {
            publishedCounts = repository.publishedChannelCounts()
            countsChecked = true
        }
    }
    fun orderedSelection() = snapshot.favorites.filter { it in selected } + selected.filter { it !in snapshot.favorites }
    fun save() {
        if (page == "sources") repository.prefs.edit { putStringSet("sources", selected) }
        else repository.saveFavorites(orderedSelection())
        refresh(false)
    }
    BoxWithConstraints {
    val appWidth = MatrixLayout.cardWidth(maxWidth, HomeCardSizing.APP_COLUMNS, 12.dp)
    Column {
        MatrixPageHeader(when(page) { "favorites" -> "Edit favorites"; "sources" -> "App channels on Home"; else -> "All apps" }, back,
            if (snapshot.apps.isEmpty()) first else null) {
            if (page == "favorites") MatrixButton(onClick = { save(); reorder(orderedSelection()) }, role = MatrixControlRole.Commit) { Text("Save & reorder") }
            if (page != "apps") MatrixButton(onClick = { save(); back() }, role = MatrixControlRole.Commit) { Text("Save") }
        }
        if (page == "sources" && countsChecked) {
            val diagText = when (val counts = publishedCounts) {
                null -> "TV listings permission is off or restricted on this TV. Google TV and YouTube TV also keep their live rows private from third-party launchers."
                else -> {
                    val publishing = snapshot.apps.count { (counts[it.id] ?: 0) > 0 }
                    "$publishing of ${snapshot.apps.size} apps publish shared Android TV rows. Google TV and YouTube TV keep their live rows private."
                }
            }
            Text(
                diagText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        MatrixScrollViewport(Modifier.weight(1f)) {
        if (snapshot.apps.isEmpty()) {
            ShimmerCardGrid(
                columns = HomeCardSizing.APP_COLUMNS,
                count = HomeCardSizing.APP_COLUMNS * 2,
                aspectRatio = 16f / 9f,
                captionBar = true,
            )
        } else {
        LazyVerticalGrid(GridCells.Fixed(HomeCardSizing.APP_COLUMNS), state = grid, cacheWindow = cacheWindow, modifier = Modifier.fillMaxSize().matrixScrollEdges({ grid.canScrollBackward }, { grid.canScrollForward }), horizontalArrangement = Arrangement.spacedBy(MatrixLayout.gap), verticalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 16.dp)) {
            itemsIndexed(snapshot.apps, key = { _, app -> app.id }, contentType = { _, _ -> "app" }) { index, app -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MatrixAppCard(app, repository, appWidth, { _, color -> MatrixAppearance.focusApp(color) }, modifier = (if (app.id == restoreId) Modifier.focusRequester(first) else Modifier).matrixChoice(checked = if (page == "apps") null else app.id in selected)
                    .onFocusChanged { if (it.isFocused) { focusedApp = app.id; inspection?.focusedOption = index; inspection?.focusedState = "app" }
                        else if (inspection?.focusedOption == index) { inspection.focusedOption = -1; inspection.focusedState = "none" } }, onLongClick = { hold(app) }) {
                    if (page == "apps") open(app) else {
                        selectedIds = ArrayList(selected.toMutableSet().apply { if (!add(app.id)) remove(app.id) })
                    }
                }
                if (page != "apps") {
                    val statePrefix = if (app.id in selected) "✓ On" else "○ Off"
                    val counts = publishedCounts
                    val chCount = if (page == "sources" && countsChecked && counts != null) {
                        val n = counts[app.id] ?: 0
                        if (n > 0) " · $n row${if (n == 1) "" else "s"}" else " · none"
                    } else ""
                    Text(statePrefix + chCount, Modifier.align(Alignment.CenterHorizontally).clearAndSetSemantics { }, style = MaterialTheme.typography.labelLarge)
                }
            } }
        }
        }
        }
    }
    LaunchedEffect(page, ids) {
        if (ids.isNotEmpty() && grid.layoutInfo.visibleItemsInfo.none { it.key == restoreId }) {
            grid.scrollToItem(restoreIndex)
        }
        withFrameNanos { }
        first.requestFocus()
    }
    }
}

