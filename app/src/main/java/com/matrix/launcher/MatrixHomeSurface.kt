@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.tv.material3.ExperimentalTvMaterial3Api::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.matrix.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalView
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
    val hazeState = rememberHazeState()
    val wallpaperReady = glassSource?.decoded != null
    val readyGeneration = glassSource?.key?.generation
    SideEffect { inspection?.updateHomeMaterial(tier, path, wallpaperReady, frostReady, readyGeneration) }
    val colors = MaterialTheme.colorScheme
    val labelFill = homeTextFill(colors.onBackground, wallpaperReady)
    val captionFill = homeTextFill(colors.onSurfaceVariant, wallpaperReady)

    val revealInset = with(LocalDensity.current) { MatrixLayout.focusInset.toPx() }
    val initialInset = with(LocalDensity.current) { 12.dp.roundToPx() }
    val verticalReveal = remember(revealInset) { object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
            ComposeRevealPolicy.distance(offset, size, containerSize, revealInset)
    } }
    DisposableEffect(inspection, list) {
        inspection?.homeColumn = list
        onDispose { inspection?.homeColumn = null }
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
            HomeHeader(clock, locale, timeFormat, dateFormat, path, hazeState, wallpaperReady, dockEntry, inputsEntry,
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
                val dockWidth = MatrixLayout.cardWidth(maxWidth, columns, 46.dp + MatrixLayout.dockInset)
                val mediaWidth = MatrixLayout.cardWidth(maxWidth, mediaColumns, MatrixLayout.channelInset)
                CompositionLocalProvider(LocalBringIntoViewSpec provides verticalReveal) {
                    LazyColumn(state = list, modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 34.dp)) {
                        if (nowPlaying != null) item(key = MatrixPrefs.NOW_PLAYING_ROW, contentType = "now-playing") {
                            NowPlayingCard(nowPlaying, focusedRow == MatrixPrefs.NOW_PLAYING_ROW, nowPlayingEntry,
                                Modifier.onSizeChanged { nowPlayingHeight = it.height }) {
                                focusedRow = MatrixPrefs.NOW_PLAYING_ROW
                                focusedCard.index = 0
                                inspection?.homeRow = -2
                                inspection?.homeCard = 0
                            }
                        }
                        item(key = favoritesKey, contentType = favoritesKey) {
                            Column(Modifier.onSizeChanged { favoritesHeight = it.height }) {
                                Column(Modifier.padding(horizontal = 55.dp).homeTextFade(labelFill)) {
                                    Text("FAVORITES · HOLD OK TO EDIT", style = MaterialTheme.typography.labelMedium)
                                    Text(if (focusedRow == favoritesKey) title else "Your favorites",
                                        style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 20.dp))
                                }
                                Box(Modifier.padding(horizontal = 46.dp).clip(RoundedCornerShape(28.dp))
                                    .background(MatrixGlass.favoritesWash)) {
                                MatrixFocusRow(dockState, MatrixLayout.dockInset, dockWidth, "favorites", availableWidth = availableWidth - 46.dp * 2,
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
                                            onLongClick = { appHold(app) }, showTitle = false) { appClick(app) } }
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
                            MatrixChannelRow(row, mediaWidth, availableWidth, mediaColumns, "channel-${rowIndex + 1}", backRow, backToken,
                                labelFill, captionFill,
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

@Composable
private fun MatrixChannelRow(row: MediaRow, width: androidx.compose.ui.unit.Dp, availableWidth: androidx.compose.ui.unit.Dp, columns: Int, rowKey: String, backRow: String, backToken: Int,
                             labelFill: Color, captionFill: Color,
                             isLastRow: Boolean = false,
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
    Column {
        Text(row.title, Modifier.padding(start = 55.dp, end = 55.dp, top = 30.dp, bottom = 12.dp)
            .homeTextFade(labelFill), style = MaterialTheme.typography.titleLarge)
        MatrixFocusRow(state, MatrixLayout.channelInset, preferred, rowKey, availableWidth, columns = if (portraitOnly) null else columns,
            fallback = if (ids.isNotEmpty()) retained else FocusRequester.Default,
            isLastRow = isLastRow) { slotWidth ->
            itemsIndexed(row.cards, key = { _, card -> card.id }, contentType = { _, _ -> "media" }) { index, card ->
                val isRetained = card.id == retainedId
                MatrixMediaCard(card, slotWidth, { focusedId = card.id; onFocus(index, card) },
                    modifier = (if (index == 0) Modifier.focusRequester(first) else Modifier).then(if (isRetained) Modifier.focusRequester(retained) else Modifier),
                    artworkWidth = if (portraitOnly) slotWidth else MatrixLayout.mediaWidth(slotWidth, card.portrait, availableWidth, columns),
                    onLongClick = { hold(card) }, captionModifier = Modifier.homeTextFade(captionFill, 8.dp)) { click(card) } }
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
                       path: HeaderTreatment, haze: HazeState, wallpaperReady: Boolean, dockEntry: FocusRequester,
                       inputsEntry: FocusRequester, initialFocus: FocusRequester, emptyDock: Boolean, searchEnabled: Boolean,
                       network: NetworkState, loading: Boolean, search: () -> Unit, inputs: () -> Unit, wifi: () -> Unit,
                       refresh: () -> Unit, apps: () -> Unit, settings: () -> Unit, onToolbarFocus: (Boolean) -> Unit,
                       onToolFocus: (FocusRequester, String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 34.dp, start = 48.dp, end = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val view = LocalView.current
        val dim = remember { GlassDim() }
        var clockDim by remember { mutableFloatStateOf(dim.middle) }
        val clockFill = homeTextFill(MaterialTheme.colorScheme.onBackground, wallpaperReady, clockDim, minimum = .22)
        Box(Modifier.weight(1f)) {
            Column(Modifier.onGloballyPositioned {
                clockDim = dim.minimumThrough((it.positionInWindow().y + it.size.height) / view.rootView.height.coerceAtLeast(1))
            }.homeTextFade(clockFill)) {
                Text("WELCOME HOME", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clock.format(timeFormat), style = MaterialTheme.typography.displayMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clock.format(dateFormat).uppercase(locale), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.homeToolbarGlass(path, haze, wallpaperReady).padding(8.dp)
            .onFocusChanged { onToolbarFocus(it.hasFocus) }
            .focusProperties {
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right ||
                        requestedFocusDirection == FocusDirection.Up) cancelFocusChange()
                }
            }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (searchEnabled) Tool(R.drawable.ic_search, "Search", search, dockEntry, onToolFocus)
            Tool(R.drawable.ic_input, "Inputs", inputs, dockEntry, onToolFocus, requester = inputsEntry,
                modifier = if (emptyDock) Modifier.focusRequester(initialFocus) else Modifier)
            Tool(if (network.ethernet) R.drawable.ic_ethernet else R.drawable.ic_wifi,
                if (network.connected) "Connected" else "Offline", wifi, dockEntry, onToolFocus, connected = network.connected)
            Tool(R.drawable.ic_home_refresh, if (loading) "Loading" else "Refresh", { if (!loading) refresh() }, dockEntry, onToolFocus)
            Tool(R.drawable.ic_apps, "All apps", apps, dockEntry, onToolFocus)
            Tool(R.drawable.ic_settings, "Settings", settings, dockEntry, onToolFocus)
        }
    }
}

@Composable
private fun Tool(icon: Int, label: String, click: () -> Unit, dockEntry: FocusRequester,
                 onFocus: (FocusRequester, String) -> Unit, modifier: Modifier = Modifier,
                 requester: FocusRequester = remember { FocusRequester() }, connected: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val labelStyle = MaterialTheme.typography.labelMedium
    val labelHeight = with(LocalDensity.current) { (labelStyle.lineHeight.toDp() + 5.dp).coerceAtLeast(25.dp) }
    Column(Modifier.width(MatrixControlStyle.toolbarSlotWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        MatrixIconButton(icon, label, click, modifier = modifier.focusRequester(requester).focusProperties { down = dockEntry }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus(requester, label)
            }, contentAlpha = if (connected || focused) 1f else HomeGlassPolicy.glyphAlpha)
        Box(Modifier.fillMaxWidth().height(labelHeight).padding(top = 5.dp), contentAlignment = Alignment.TopCenter) {
            if (focused) Text(label, style = labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

