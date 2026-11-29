@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.tv.material3.ExperimentalTvMaterial3Api::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.matrix.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.matrix.launcher.core.HomeCardSizing
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest

/** Read by Back's event handler; horizontal movement need not recompose the Home tree. */
private class HomeCardPosition(var index: Int = 0)

private const val favoritesKey = "favorites"
private const val editFavoritesKey = "edit-favorites"

private fun LazyListState.shows(key: String) = layoutInfo.visibleItemsInfo.any { it.key == key }
private fun LazyListState.atTop() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

@Composable
internal fun MatrixHome(snapshot: HomeSnapshot, loading: Boolean, clock: LocalDateTime, repository: ComposeHomeRepository, active: Boolean,
                       wallpaper: String?, network: NetworkState, homeRequest: Int,
                       settings: () -> Unit, apps: () -> Unit, refresh: () -> Unit, inputs: () -> Unit, wifi: () -> Unit, search: () -> Unit,
                       appClick: (LaunchApp) -> Unit, favoritesEdit: () -> Unit,
                       mediaClick: (MediaCard) -> Unit, mediaHold: (MediaRow, MediaCard) -> Unit, appHold: (LaunchApp) -> Unit) {
    var title by remember { mutableStateOf("Your favorites") }
    val locale = LocalLocale.current.platformLocale
    val timeFormat = remember(locale) { DateTimeFormatter.ofPattern("h:mm a", locale) }
    val dateFormat = remember(locale) { DateTimeFormatter.ofPattern("EEEE d MMMM", locale) }
    val focusArtwork = rememberMatrixArtworkFocus(repository, active)
    val initialFocus = remember { FocusRequester() }
    // Retain nearby rows across direction changes instead of repeatedly disposing their focus/layout nodes.
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = 1f) }
    val list = rememberLazyListState(cacheWindow = cacheWindow)
    val dockCache = remember { LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 1f) }
    val dockState = rememberLazyListState(cacheWindow = dockCache)
    val scope = rememberCoroutineScope()
    val inspection = LocalMatrixUiInspection.current
    var focusedRow by remember { mutableStateOf("favorites") }
    var focusedFavId by rememberSaveable { mutableStateOf<String?>(null) }
    val dockEntry = remember { FocusRequester() }
    val nowPlayingEntry = remember { FocusRequester() }
    val inputsEntry = remember { FocusRequester() }
    val searchEnabled = repository.prefs.getBoolean("home_search_enabled", true)
    var lastTool by remember(searchEnabled) { mutableStateOf(inputsEntry) }
    var toolbarFocused by remember { mutableStateOf(false) }
    val focusedCard = remember { HomeCardPosition() }
    var backRow by remember { mutableStateOf("") }
    var backToken by remember { mutableIntStateOf(0) }
    var focusMove by remember { mutableStateOf<Job?>(null) }
    val homeActive by rememberUpdatedState(active)
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { focusMove?.cancel() }
    LaunchedEffect(active, toolbarFocused) {
        if (!active || (focusedRow == "header" && !toolbarFocused)) focusMove?.cancel()
    }

    val glassSource = LocalMatrixGlassSource.current
    val tier = LocalMatrixCapabilities.current.material
    val frostReady = wallpaper != null && glassSource?.blurred != null
    val path = headerTreatment(tier, active, android.os.Build.VERSION.SDK_INT, frostReady)
    val liveBlur = path == HeaderTreatment.LIVE
    val rowGlass = homeFrostTreatment(tier, frostReady)
    val hazeState = rememberHazeState()
    val wallpaperReady = glassSource?.decoded != null
    val readyGeneration = glassSource?.key?.generation
    SideEffect { inspection?.updateHomeMaterial(tier, path, wallpaperReady, frostReady, readyGeneration) }

    val revealInset = with(LocalDensity.current) { MatrixLayout.focusInset.toPx() }
    val initialInset = with(LocalDensity.current) { 12.dp.roundToPx() }
    val verticalReveal = remember(revealInset) { object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
            ComposeRevealPolicy.distance(offset, size, containerSize, revealInset)
    } }
    DisposableEffect(inspection, list) {
        inspection?.homeColumn = list
        onDispose {
            inspection?.homeColumn = null
            inspection?.homeViewportBounds = null
            inspection?.firstFavoriteBounds = null
            inspection?.firstChannelHeading = null
            inspection?.firstChannelCard = null
            inspection?.focusedChannelCard = null
        }
    }

    val favorites = remember(snapshot.favorites, snapshot.apps) {
        snapshot.favorites.mapNotNull { id -> snapshot.apps.find { it.id == id } }
    }
    val dockTargetIndex by remember(favorites) { derivedStateOf {
        if (focusedFavId == editFavoritesKey) favorites.size
        else favorites.indexOfFirst { it.id == focusedFavId }.coerceAtLeast(0)
    } }
    fun dockTargetKey() = favorites.getOrNull(dockTargetIndex)?.id ?: editFavoritesKey
    val nowPlaying = snapshot.rows.firstOrNull { it.id == MatrixPrefs.NOW_PLAYING_ROW }?.nowPlaying
    val contentRows = remember(snapshot.rows) { snapshot.rows.filterNot { it.id == MatrixPrefs.NOW_PLAYING_ROW } }
    val favoritesIndex = if (nowPlaying == null) 0 else 1
    var favoritesHeight by remember { mutableIntStateOf(0) }
    var nowPlayingHeight by remember { mutableIntStateOf(0) }
    var favoritesTextHeight by remember { mutableIntStateOf(0) }
    var dockHeight by remember { mutableIntStateOf(0) }
    var firstHeadingHeight by remember { mutableIntStateOf(0) }

    // Keep the top grouping visible when it fits. On short viewports the focused tile owns reveal.
    LaunchedEffect(list, active, favoritesIndex, initialInset) {
        if (!active) return@LaunchedEffect
        snapshotFlow { focusedRow to (focusMove != null) }.collectLatest { (row, moving) ->
            val groupFits = favoritesHeight > 0 && (favoritesIndex == 0 || nowPlayingHeight > 0) &&
                initialInset + favoritesHeight + (if (favoritesIndex == 0) 0 else nowPlayingHeight) <=
                list.layoutInfo.viewportSize.height
            if (!moving && !list.atTop() && (row == "header" || (row == favoritesKey && groupFits))) {
                list.animateScrollToItem(0)
            }
        }
    }

    suspend fun resetHome() {
        focusedFavId = favorites.firstOrNull()?.id
        list.scrollToItem(0)
        if (favorites.isNotEmpty() && !list.shows(favoritesKey)) list.scrollToItem(favoritesIndex)
        if (favorites.isNotEmpty()) dockState.scrollToItem(0)
        withFrameNanos { }
        if (homeActive) initialFocus.requestFocus()
    }

    BackHandler(enabled = active) {
        focusMove?.cancel()
        if (focusedRow != favoritesKey && focusedRow != "header" && focusedCard.index > 0) {
            backRow = focusedRow
            backToken++
        } else if (focusedRow == favoritesKey && focusedCard.index > 0) {
            focusedFavId = favorites.firstOrNull()?.id
            scope.launch { dockState.scrollToItem(0); withFrameNanos { }; initialFocus.requestFocus() }
        } else {
            scope.launch { resetHome() }
        }
    }
    LaunchedEffect(nowPlaying != null) {
        if (nowPlaying == null && focusedRow == MatrixPrefs.NOW_PLAYING_ROW && active) resetHome()
    }

    fun moveToRow(target: String, trace: MatrixUiInspection.VerticalMove?) {
        val source = focusedRow
        val requester = if (target == favoritesKey) dockEntry else nowPlayingEntry
        val index = if (target == favoritesKey) favoritesIndex else 0
        trace?.target = target
        focusMove = scope.launch {
            try {
                if (!list.shows(target)) list.scrollToItem(index)
                if (target == favoritesKey && !dockState.shows(dockTargetKey())) dockState.scrollToItem(dockTargetIndex)
                withFrameNanos { }
                if (homeActive && focusedRow == source && (source != "header" || toolbarFocused)) {
                    val placed = list.shows(target) && (target != favoritesKey || dockState.shows(dockTargetKey()))
                    val moved = placed && requester.requestFocus(if (target == favoritesKey) FocusDirection.Down else FocusDirection.Up)
                    trace?.result = if (moved) "moved" else "blocked"
                }
            } finally {
                if (trace?.result == "pending") trace.result = "cancelled"
                focusMove = null
            }
        }
    }
    val columns = HomeCardSizing.dockColumns(favorites.size)
    val mediaColumns = HomeCardSizing.contentColumns(MatrixSafeMode.effectiveColumns(repository.prefs, repository.safeMode))
    MatrixBackdropSurface(
        backdropModifier = if (liveBlur) Modifier.hazeSource(state = hazeState) else Modifier,
        artworkBackdrop = wallpaper == null
    ) {
        Column(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val down = event.key == Key.DirectionDown
            if (!homeActive || (!down && event.key != Key.DirectionUp) || event.type != KeyEventType.KeyDown) {
                return@onPreviewKeyEvent false
            }
            val repeat = event.nativeKeyEvent.repeatCount
            if (inspection != null) {
                inspection.navigationDowns++
                if (repeat > 0) inspection.navigationRepeats++
            }
            val trace = inspection?.takeIf { it.traceHomeNavigation }?.let {
                MatrixUiInspection.VerticalMove(if (down) "Down" else "Up", repeat, it.homeFocus())
                    .also { move -> it.verticalMove = move }
            }
            if (focusMove != null || ComposeRevealPolicy.deferRepeat(repeat, list.isScrollInProgress)) {
                if (repeat > 0 && inspection != null) inspection.deferredRepeats++
                trace?.result = "deferred"
                return@onPreviewKeyEvent true
            }
            if (down && toolbarFocused && (!list.shows(favoritesKey) || !dockState.shows(dockTargetKey()))) {
                if (repeat == 0) moveToRow(favoritesKey, trace) else trace?.result = "deferred"
                return@onPreviewKeyEvent true
            }
            if (!down && (focusedRow == favoritesKey || focusedRow == MatrixPrefs.NOW_PLAYING_ROW)) {
                if (focusedRow == favoritesKey && nowPlaying != null) {
                    if (list.shows(MatrixPrefs.NOW_PLAYING_ROW)) {
                        val moved = nowPlayingEntry.requestFocus(FocusDirection.Up)
                        trace?.target = MatrixPrefs.NOW_PLAYING_ROW
                        trace?.result = if (moved) "moved" else "blocked"
                    } else if (repeat == 0) moveToRow(MatrixPrefs.NOW_PLAYING_ROW, trace)
                    else trace?.result = "deferred"
                } else {
                    val moved = lastTool.requestFocus(FocusDirection.Up) ||
                        (lastTool != inputsEntry && inputsEntry.requestFocus(FocusDirection.Up))
                    trace?.target = inspection.homeFocus() ?: "toolbar"
                    trace?.result = if (moved) "moved" else "blocked"
                }
                return@onPreviewKeyEvent true
            }
            if (trace != null) {
                if (down && toolbarFocused) trace.target = favoritesKey
                scope.launch {
                    withFrameNanos { }
                    val target = inspection.homeFocus()
                    trace.result = if (target == trace.source) "stayed" else "moved"
                    if (trace.result == "moved") trace.target = target
                }
            }
            false
        }) {
            HomeHeader(clock, locale, timeFormat, dateFormat, path, hazeState, wallpaper == null, dockEntry, inputsEntry,
                initialFocus, favorites.isEmpty(), searchEnabled, network, loading,
                search, inputs, wifi, refresh, apps, settings,
                onToolbarFocus = { toolbarFocused = it },
                onToolFocus = { requester, label ->
                    lastTool = requester
                    focusedRow = "header"
                    focusedCard.index = 0
                    inspection?.homeRow = -1
                    inspection?.homeCard = -1
                    inspection?.focusedTool = label
                })
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 16.dp).clipToBounds()) {
                val availableWidth = maxWidth
                val viewportHeight = maxHeight
                val dockWidth = MatrixLayout.cardWidth(maxWidth, columns, MatrixLayout.channelInset)
                val mediaWidth = MatrixLayout.cardWidth(maxWidth, mediaColumns, MatrixLayout.channelInset)
                val typography = MaterialTheme.typography
                val compactPreview = contentRows.isNotEmpty() && with(LocalDensity.current) {
                    val labels = if (favoritesTextHeight > 0) favoritesTextHeight
                        else typography.labelMedium.lineHeight.roundToPx() + typography.headlineLarge.lineHeight.roundToPx() + 6.dp.roundToPx()
                    val dock = if (dockHeight > 0) dockHeight else (dockWidth * (9f / 16f) + MatrixLayout.dockInset * 2).roundToPx()
                    val heading = if (firstHeadingHeight > 0) firstHeadingHeight else typography.titleLarge.lineHeight.roundToPx()
                    val playback = if (nowPlaying == null) 0 else nowPlayingHeight
                    viewportHeight.roundToPx() < initialInset + playback + labels + dock + heading +
                        (20.dp + 30.dp + 12.dp + 72.dp).roundToPx()
                }
                CompositionLocalProvider(LocalBringIntoViewSpec provides verticalReveal) {
                    LazyColumn(state = list, modifier = Modifier.fillMaxSize().onGloballyPositioned {
                        inspection?.homeViewportBounds = it
                    },
                        contentPadding = PaddingValues(top = 12.dp, bottom = 34.dp)) {
                        if (nowPlaying != null) item(key = MatrixPrefs.NOW_PLAYING_ROW, contentType = "now-playing") {
                            NowPlayingCard(nowPlaying, focusedRow == MatrixPrefs.NOW_PLAYING_ROW, nowPlayingEntry, rowGlass,
                                Modifier.onSizeChanged { nowPlayingHeight = it.height }, scrolling = { list.isScrollInProgress }) {
                                focusedRow = MatrixPrefs.NOW_PLAYING_ROW
                                focusedCard.index = 0
                                inspection?.homeRow = -2
                                inspection?.homeCard = 0
                            }
                        }
                        item(key = favoritesKey, contentType = favoritesKey) {
                            Column(Modifier.onSizeChanged { favoritesHeight = it.height }) {
                                val text = rememberHomeTextSection(MaterialTheme.colorScheme.onBackground,
                                    listOf(GlassContrast.text, GlassContrast.largeTextAndBoundary),
                                    scrolling = { list.isScrollInProgress }, artworkBackdrop = wallpaper == null)
                                Column(Modifier.onSizeChanged { favoritesTextHeight = it.height }
                                    .padding(horizontal = MatrixLayout.homeArtworkEdge).then(text.background())) {
                                    Text("FAVORITES · HOLD OK TO EDIT", text.band(0), color = text.color,
                                        style = text.style(MaterialTheme.typography.labelMedium))
                                    Box(Modifier.padding(top = 6.dp)) {
                                        Text(if (focusedRow == favoritesKey) title else "Your favorites",
                                            Modifier.fillMaxWidth().then(text.band(1)),
                                            style = text.style(MaterialTheme.typography.headlineLarge), color = text.color,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Spacer(Modifier.height(if (compactPreview) 8.dp else 20.dp))
                                HomeDockGlass(rowGlass,
                                    Modifier.padding(horizontal = MatrixLayout.dockTrayInset).onSizeChanged { dockHeight = it.height }) {
                                    MatrixFocusRow(dockState, MatrixLayout.dockInset, dockWidth, "favorites",
                                        availableWidth = availableWidth - MatrixLayout.dockTrayInset * 2,
                                        columns = columns, verticalInset = MatrixLayout.dockInset,
                                        fallback = dockEntry, restoreChild = false,
                                        isLastRow = contentRows.isEmpty()) { slotWidth ->
                                        itemsIndexed(favorites, key = { _, app -> app.id }, contentType = { _, _ -> "app" }) { index, app ->
                                            val isTarget = index == dockTargetIndex
                                            MatrixAppCard(app, repository, slotWidth,
                                                { name, color ->
                                                    focusedRow = favoritesKey
                                                    focusedCard.index = index
                                                    focusedFavId = app.id
                                                    inspection?.homeRow = 0
                                                    inspection?.homeCard = index
                                                    focusArtwork("")
                                                    title = name
                                                    MatrixAppearance.focusApp(color)
                                                },
                                                modifier = (if (index == 0) Modifier.focusRequester(initialFocus) else Modifier)
                                                    .then(if (isTarget) Modifier.focusRequester(dockEntry) else Modifier),
                                                onLongClick = { appHold(app) }, showTitle = false,
                                                artworkBounds = if (inspection != null && index == 0) {
                                                    { inspection.firstFavoriteBounds = it }
                                                } else null) { appClick(app) }
                                        }
                                        item(key = editFavoritesKey, contentType = "action") {
                                            val isTarget = favorites.size == dockTargetIndex
                                            MatrixActionCard("Edit favorites", R.drawable.ic_edit_favorites, slotWidth, favoritesEdit,
                                                modifier = if (isTarget) Modifier.focusRequester(dockEntry) else Modifier) {
                                                focusedRow = favoritesKey
                                                focusedCard.index = favorites.size
                                                focusedFavId = editFavoritesKey
                                                inspection?.homeRow = 0
                                                inspection?.homeCard = favorites.size
                                                title = "Edit favorites"
                                                focusArtwork("")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (contentRows.isEmpty()) item(key = "status", contentType = "status") { Text(snapshot.status, Modifier.padding(48.dp), style = MaterialTheme.typography.bodyMedium) }
                        itemsIndexed(contentRows, key = { _, row -> row.id }, contentType = { _, _ -> "channel" }) { rowIndex, row ->
                            MatrixChannelRow(row, mediaWidth, availableWidth, viewportHeight, mediaColumns,
                                "channel-${rowIndex + 1}", backRow, backToken,
                                scrolling = { list.isScrollInProgress }, artworkBackdrop = wallpaper == null,
                                firstHeading = if (rowIndex == 0) { height -> firstHeadingHeight = height } else null,
                                compactPreview = rowIndex == 0 && compactPreview,
                                isLastRow = rowIndex == contentRows.lastIndex,
                                onFocus = { index, card -> focusedRow = row.id; focusedCard.index = index; inspection?.homeRow = rowIndex + 1; inspection?.homeCard = index; focusArtwork(card.image) },
                                click = mediaClick, hold = { mediaHold(row, it) }, backHandled = { backRow = "" })
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(favorites.isNotEmpty(), homeRequest) {
        if (active) {
            focusMove?.cancel()
            resetHome()
        }
    }
}

private class HomeCaptionBounds {
    var top by mutableIntStateOf(Int.MAX_VALUE)
        private set
    var bottom by mutableIntStateOf(0)
        private set

    fun include(start: Int, end: Int) {
        top = minOf(top, start)
        bottom = maxOf(bottom, end)
    }
}

@Composable
private fun MatrixChannelRow(row: MediaRow, width: Dp, availableWidth: Dp, viewportHeight: Dp, columns: Int,
                             rowKey: String, backRow: String, backToken: Int, scrolling: () -> Boolean, artworkBackdrop: Boolean,
                             firstHeading: ((Int) -> Unit)?, compactPreview: Boolean, isLastRow: Boolean,
                             onFocus: (Int, MediaCard) -> Unit, click: (MediaCard) -> Unit, hold: (MediaCard) -> Unit, backHandled: () -> Unit) {
    val portraitOnly = remember(row.cards) { row.cards.isNotEmpty() && row.cards.all { it.portrait } }
    val preferred = MatrixLayout.mediaWidth(width, portraitOnly, availableWidth, columns)
    val rowCache = remember { LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 1f) }
    val state = rememberLazyListState(cacheWindow = rowCache)
    val first = remember { FocusRequester() }
    val retained = remember { FocusRequester() }
    var focusedId by rememberSaveable(row.id) { mutableStateOf<String?>(null) }
    val ids = remember(row.cards) { row.cards.map { it.id } }
    val retainedId = ids.getOrNull(matrixRestoreIndex(ids, focusedId))
    val inspection = LocalMatrixUiInspection.current
    val backdrop = LocalMatrixBackdrop.current
    val density = LocalDensity.current
    val captions = rememberHomeTextSection(MaterialTheme.colorScheme.onSurfaceVariant,
        scrolling = { scrolling() || state.isScrollInProgress }, artworkBackdrop = artworkBackdrop)
    val captionBounds = remember(row.cards, preferred, viewportHeight, density) { HomeCaptionBounds() }
    val inset = with(density) { MatrixLayout.focusInset.roundToPx() }
    val rail = with(density) { MatrixLayout.channelInset.toPx() }
    var mediaBounds by remember { mutableStateOf<HomeCrop?>(null) }
    LaunchedEffect(captions, captionBounds, inset, rail) {
        snapshotFlow {
            val bounds = mediaBounds
            if (bounds == null || captionBounds.bottom == 0) null else {
                HomeCrop(bounds.left + rail, bounds.top + inset + captionBounds.top,
                    bounds.right - rail, bounds.top + inset + captionBounds.bottom)
            }
        }.collect { captions.bands[0] = it }
    }
    Column {
        val text = rememberHomeTextSection(MaterialTheme.colorScheme.onBackground, scrolling = scrolling,
            artworkBackdrop = artworkBackdrop)
        Box(Modifier.padding(horizontal = MatrixLayout.homeArtworkEdge)
            .padding(top = if (compactPreview) 16.dp else 30.dp, bottom = if (compactPreview) 8.dp else 12.dp)) {
            val observe = if (firstHeading != null) Modifier.onGloballyPositioned {
                inspection?.firstChannelHeading = it
                firstHeading(it.size.height)
            } else Modifier
            Text(row.title, text.band(0).then(text.background()).then(observe),
                style = text.style(MaterialTheme.typography.titleLarge), color = text.color)
        }
        Box(Modifier.onGloballyPositioned { mediaBounds = it.homeCrop(backdrop) }.then(captions.background(limitToRow = true))) {
            MatrixFocusRow(state, MatrixLayout.channelInset, preferred, rowKey, availableWidth, columns = if (portraitOnly) null else columns,
                fallback = if (ids.isNotEmpty()) retained else FocusRequester.Default,
                isLastRow = isLastRow) { slotWidth ->
                itemsIndexed(row.cards, key = { _, card -> card.id }, contentType = { _, _ -> "media" }) { index, card ->
                    val isRetained = card.id == retainedId
                    val bounds = remember(inspection, card.id) { inspection?.let { MatrixHomeCardBounds() } }
                    if (firstHeading != null && index == 0 && inspection != null) {
                        DisposableEffect(bounds) {
                            inspection.firstChannelCard = bounds
                            onDispose { if (inspection.firstChannelCard === bounds) inspection.firstChannelCard = null }
                        }
                    }
                    MatrixMediaCard(card, slotWidth, {
                        focusedId = card.id
                        inspection?.focusedChannelCard = bounds
                        onFocus(index, card)
                    }, modifier = (if (index == 0) Modifier.focusRequester(first) else Modifier)
                        .then(if (isRetained) Modifier.focusRequester(retained) else Modifier),
                        artworkWidth = if (portraitOnly) slotWidth else MatrixLayout.mediaWidth(slotWidth, card.portrait, availableWidth, columns),
                        onLongClick = { hold(card) },
                        home = HomeMediaCardLayout(viewportHeight, captions, captionBounds::include, bounds)) { click(card) }
                }
            }
        }
    }
    LaunchedEffect(backToken) { if (backToken > 0 && backRow == row.id && row.cards.isNotEmpty()) {
        focusedId = row.cards.firstOrNull()?.id
        state.scrollToItem(0); withFrameNanos { }; first.requestFocus()
        // A reconstructed lazy row must not replay an already-consumed Back request.
        backHandled()
    } }
}

@Composable
private fun HomeHeader(clock: LocalDateTime, locale: Locale, timeFormat: DateTimeFormatter, dateFormat: DateTimeFormatter,
                       path: HeaderTreatment, haze: HazeState, artworkBackdrop: Boolean, dockEntry: FocusRequester,
                       inputsEntry: FocusRequester, initialFocus: FocusRequester, emptyDock: Boolean, searchEnabled: Boolean,
                       network: NetworkState, loading: Boolean, search: () -> Unit, inputs: () -> Unit, wifi: () -> Unit,
                       refresh: () -> Unit, apps: () -> Unit, settings: () -> Unit, onToolbarFocus: (Boolean) -> Unit,
                       onToolFocus: (FocusRequester, String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 34.dp, start = 48.dp, end = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val text = rememberHomeTextSection(MaterialTheme.colorScheme.onBackground,
            listOf(GlassContrast.text, GlassContrast.largeTextAndBoundary, GlassContrast.text),
            artworkBackdrop = artworkBackdrop)
        Box(Modifier.weight(1f)) {
            Column(text.background()) {
                Text("WELCOME HOME", text.band(0), color = text.color, style = text.style(MaterialTheme.typography.labelLarge),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clock.format(timeFormat), text.band(1), color = text.color, style = text.style(MaterialTheme.typography.displayMedium),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clock.format(dateFormat).uppercase(locale), text.band(2), color = text.color, style = text.style(MaterialTheme.typography.bodyMedium),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HomeChrome(path, haze = haze) { chrome ->
            Row(Modifier.padding(8.dp)
                .onFocusChanged { onToolbarFocus(it.hasFocus) }
                .focusProperties {
                    onExit = {
                        if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right ||
                            requestedFocusDirection == FocusDirection.Up) cancelFocusChange()
                    }
                }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (searchEnabled) Tool(R.drawable.ic_search, "Search", search, dockEntry, chrome, onToolFocus)
                Tool(R.drawable.ic_input, "Inputs", inputs, dockEntry, chrome, onToolFocus, requester = inputsEntry,
                    modifier = if (emptyDock) Modifier.focusRequester(initialFocus) else Modifier)
                Tool(if (network.ethernet) R.drawable.ic_ethernet else R.drawable.ic_wifi,
                    if (network.connected) "Connected" else "Offline", wifi, dockEntry, chrome, onToolFocus, connected = network.connected)
                Tool(R.drawable.ic_home_refresh, if (loading) "Loading" else "Refresh", { if (!loading) refresh() }, dockEntry, chrome, onToolFocus)
                Tool(R.drawable.ic_apps, "All apps", apps, dockEntry, chrome, onToolFocus)
                Tool(R.drawable.ic_settings, "Settings", settings, dockEntry, chrome, onToolFocus)
            }
        }
    }
}

@Composable
private fun Tool(icon: Int, label: String, click: () -> Unit, dockEntry: FocusRequester,
                 chrome: HomeGlassPolicy.ChromeTone, onFocus: (FocusRequester, String) -> Unit, modifier: Modifier = Modifier,
                 requester: FocusRequester = remember { FocusRequester() }, connected: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val labelStyle = MaterialTheme.typography.labelMedium
    val labelHeight = with(LocalDensity.current) { (labelStyle.lineHeight.toDp() + 5.dp).coerceAtLeast(25.dp) }
    Column(Modifier.width(MatrixControlStyle.toolbarSlotWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        MatrixIconButton(icon, label, click, modifier = modifier.focusRequester(requester).focusProperties { down = dockEntry }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus(requester, label)
            }, contentAlpha = if (connected || focused) 1f else HomeGlassPolicy.glyphAlpha, chrome = chrome)
        Box(Modifier.fillMaxWidth().height(labelHeight).padding(top = 5.dp), contentAlignment = Alignment.TopCenter) {
            if (focused) Text(label, color = Color(chrome.foreground), style = labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

