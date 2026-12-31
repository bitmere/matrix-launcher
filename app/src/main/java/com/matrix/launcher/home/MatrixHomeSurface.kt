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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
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
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.CachePolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch

/** Read by Back's event handler; horizontal movement need not recompose the Home tree. */
private class HomeCardPosition(var index: Int = 0)

private const val favoritesKey = "favorites"
private const val editFavoritesKey = "edit-favorites"

private fun LazyListState.shows(key: String) = layoutInfo.visibleItemsInfo.any { it.key == key }

@Composable
internal fun MatrixHome(snapshot: HomeSnapshot, loading: Boolean, clockProvider: () -> LocalDateTime, repository: ComposeHomeRepository, active: Boolean,
                       wallpaper: String?, network: NetworkState, homeRequest: Int,
                       cinema: MediaCard?, movieFocus: (MediaCard?) -> Unit,
                       settings: () -> Unit, apps: () -> Unit, refresh: () -> Unit, inputs: () -> Unit, wifi: () -> Unit, search: () -> Unit,
                       liveTv: () -> Unit = {},
                       appClick: (LaunchApp) -> Unit, favoritesEdit: () -> Unit,
                       mediaClick: (MediaCard) -> Unit, mediaHold: (MediaRow, MediaCard) -> Unit, appHold: (LaunchApp) -> Unit) {
    var title by remember { mutableStateOf("Your favorites") }
    val locale = LocalConfiguration.current.locales[0]
    val timeFormat = remember(locale) { DateTimeFormatter.ofPattern("h:mm a", locale) }
    val dateFormat = remember(locale) { DateTimeFormatter.ofPattern("EEEE d MMMM", locale) }
    val focusArtwork = rememberMatrixArtworkFocus(repository, active)
    val initialFocus = remember { FocusRequester() }
    // The first Down reveals a full row and part of the next one. Give the
    // vertical list priority over speculative cards to the right of each row.
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 1.5f, behindFraction = .35f) }
    val list = rememberLazyListState()
    val dockCache = remember { LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .5f) }
    val dockState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val inspection = LocalMatrixUiInspection.current
    var focusedRow by remember { mutableStateOf("favorites") }
    val focusedFavRef = rememberSaveable(saver = focusedCardRefSaver) { FocusedCardRef(null) }
    val dockEntry = remember { FocusRequester() }
    val nowPlayingEntry = remember { FocusRequester() }
    val inputsEntry = remember { FocusRequester() }
    val searchEnabled = repository.prefs.getBoolean("home_search_enabled", true)
    val liveTvEnabled = repository.prefs.getBoolean(MatrixPrefs.HOME_LIVE_TV_ENABLED, true)
    var lastTool by remember(searchEnabled, liveTvEnabled) { mutableStateOf(inputsEntry) }
    var toolbarFocused by remember { mutableStateOf(false) }
    val focusedCard = remember { HomeCardPosition() }
    var backRow by remember { mutableStateOf("") }
    var backToken by remember { mutableIntStateOf(0) }
    var focusMove by remember { mutableStateOf<Job?>(null) }
    var resettingHome by remember { mutableStateOf(false) }
    var handledHomeRequest by remember { mutableIntStateOf(-1) }
    var hadFavorites by remember { mutableStateOf(false) }
    val homeActive by rememberUpdatedState(active)
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { focusMove?.cancel() }
    LaunchedEffect(active, toolbarFocused) {
        if (!active || (focusedRow == "header" && !toolbarFocused)) focusMove?.cancel()
    }

    val glassSource = LocalMatrixGlassSource.current
    val tier = LocalMatrixCapabilities.current.material
    val allowMotion = LocalMatrixCapabilities.current.transitions
    val frostReady = wallpaper != null && glassSource?.blurred != null
    val rowGlass = homeFrostTreatment(tier, frostReady)
    val toolbarWarp = toolbarWarpBackend(tier, android.os.Build.VERSION.SDK_INT).takeIf { frostReady }
    val wallpaperReady = glassSource?.decoded != null
    val readyGeneration = glassSource?.key?.generation

    val revealInset = with(LocalDensity.current) { MatrixLayout.focusInset.toPx() }
    val verticalReveal = remember(revealInset) { object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
            // Read the current focus during reveal. Updating it does not recompose all of Home.
            val row = focusedRow
            return if (row != "header" && row != MatrixPrefs.NOW_PLAYING_ROW && row != favoritesKey) {
                ComposeRevealPolicy.contentRowDistance(offset, size, containerSize)
            } else {
                ComposeRevealPolicy.distance(offset, size, containerSize, revealInset)
            }
        }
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
    val dockRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val editFavRequester = remember { FocusRequester() }
    fun dockTargetIndex(): Int =
        if (focusedFavRef.id == editFavoritesKey) favorites.size
        else favorites.indexOfFirst { it.id == focusedFavRef.id }.coerceAtLeast(0)
    fun dockTargetKey() = favorites.getOrNull(dockTargetIndex())?.id ?: editFavoritesKey
    fun dockTargetRequester(): FocusRequester =
        if (dockTargetKey() == editFavoritesKey) editFavRequester else dockRequesters[dockTargetKey()] ?: initialFocus
    val nowPlaying = remember(snapshot.rows) {
        snapshot.rows.firstOrNull { it.id == MatrixPrefs.NOW_PLAYING_ROW }?.nowPlaying
    }
    val contentRows = remember(snapshot.rows) { snapshot.rows.filterNot { it.id == MatrixPrefs.NOW_PLAYING_ROW } }
    val firstPlayableRow = remember(contentRows) { contentRows.firstOrNull { it.cards.isNotEmpty() }?.id }
    val favoritesIndex = if (nowPlaying == null) 0 else 1
    var favoritesContentHeight by remember { mutableIntStateOf(0) }
    var nowPlayingHeight by remember(nowPlaying != null) { mutableIntStateOf(0) }
    var favoritesTextHeight by remember { mutableIntStateOf(0) }
    var dockHeight by remember { mutableIntStateOf(0) }
    var heroTopPx by remember { mutableIntStateOf(0) }
    var lastRowHeight by remember(contentRows.lastOrNull()?.id) { mutableIntStateOf(0) }

    // Only the hero needs a settled anchor. Channel rows already reveal their full
    // heading/card bounds atomically; a second scroll here fights that animation.
    LaunchedEffect(list, active, favoritesIndex) {
        if (!active) return@LaunchedEffect
        snapshotFlow {
            if (resettingHome || focusMove != null || list.isScrollInProgress) return@snapshotFlow null
            when (focusedRow) {
                "header", MatrixPrefs.NOW_PLAYING_ROW -> 0
                favoritesKey -> {
                    if (favoritesIndex == 0) 0
                    else {
                        if (nowPlayingHeight == 0 || favoritesContentHeight == 0) return@snapshotFlow null
                        HomePosterLayout.favoritesAnchor(
                            viewport = list.layoutInfo.viewportSize.height,
                            topInset = 0,
                            favoritesHeight = favoritesContentHeight,
                            playbackHeight = heroTopPx + nowPlayingHeight,
                        )
                    }
                }
                else -> null
            }?.takeUnless { list.firstVisibleItemIndex == it && list.firstVisibleItemScrollOffset == 0 }
        }.collect { anchor ->
            if (anchor != null) {
                if (allowMotion) list.animateScrollToItem(anchor)
                else list.scrollToItem(anchor)
            }
        }
    }

    suspend fun resetHome(): Boolean {
        resettingHome = true
        try {
            focusMove?.cancelAndJoin()
            focusMove = null
            focusedRow = favoritesKey
            focusedCard.index = 0
            focusedFavRef.id = favorites.firstOrNull()?.id
            list.scrollToItem(0)
            if (!list.shows(favoritesKey)) list.scrollToItem(favoritesIndex)
            if (favorites.isNotEmpty()) dockState.scrollToItem(0)
            // Dialog dismissal and lazy placement may settle on different frames.
            // A failed focus attempt must not consume the explicit Home request.
            repeat(3) {
                withFrameNanos { }
                if (!homeActive) return false
                val target = when {
                    favorites.isNotEmpty() -> initialFocus
                    loading -> inputsEntry
                    else -> editFavRequester
                }
                if (target.requestFocus()) return true
            }
            return false
        } finally {
            resettingHome = false
        }
    }

    BackHandler(enabled = active) {
        if (resettingHome) return@BackHandler
        focusMove?.cancel()
        if (focusedRow != favoritesKey && focusedRow != "header" && focusedCard.index > 0) {
            backRow = focusedRow
            backToken++
        } else if (focusedRow == favoritesKey && focusedCard.index > 0) {
            focusedFavRef.id = favorites.firstOrNull()?.id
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
        val requester = if (target == favoritesKey) dockTargetRequester() else nowPlayingEntry
        val index = if (target == favoritesKey) {
            if (favoritesIndex == 0) 0
            else HomePosterLayout.favoritesAnchor(
                viewport = list.layoutInfo.viewportSize.height,
                topInset = 0,
                favoritesHeight = favoritesContentHeight,
                playbackHeight = heroTopPx + nowPlayingHeight,
            ) ?: favoritesIndex
        } else 0
        trace?.target = target
        focusMove = scope.launch {
            try {
                if (list.firstVisibleItemIndex != index || list.firstVisibleItemScrollOffset != 0) {
                    if (allowMotion) list.animateScrollToItem(index)
                    else list.scrollToItem(index)
                }
                if (target == favoritesKey && !dockState.shows(dockTargetKey())) dockState.scrollToItem(dockTargetIndex())
                withFrameNanos { }
                if (homeActive && focusedRow == source && (source != "header" || toolbarFocused)) {
                    val placed = list.shows(target) && (target != favoritesKey || dockState.shows(dockTargetKey()))
                    val moved = placed && requester.requestFocus(if (target == favoritesKey) FocusDirection.Down else FocusDirection.Up)
                    trace?.result = if (moved) "moved" else "blocked"
                }
            } finally {
                if (trace?.result == "pending") trace.result = "cancelled"
                // A fresh press can replace this job before cancellation finishes.
                if (focusMove === coroutineContext[Job]) focusMove = null
            }
        }
    }
    val columns = HomeCardSizing.dockColumns(favorites.size)
    val mediaColumns = HomeCardSizing.contentColumns(MatrixSafeMode.effectiveColumns(repository.prefs, repository.safeMode))
    MatrixBackdropSurface(artworkBackdrop = wallpaper == null) {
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
            if (resettingHome || ComposeRevealPolicy.deferRepeat(repeat, list.isScrollInProgress, focusMove != null)) {
                if (repeat > 0 && inspection != null) inspection.deferredRepeats++
                trace?.result = "deferred"
                return@onPreviewKeyEvent true
            }
            if (focusMove != null && repeat == 0) {
                focusMove?.cancel()
                focusMove = null
            }
            if (down && toolbarFocused && (!list.shows(favoritesKey) || !dockState.shows(dockTargetKey()))) {
                moveToRow(favoritesKey, trace)
                return@onPreviewKeyEvent true
            }
            if (!down && focusedRow == contentRows.firstOrNull()?.id) {
                moveToRow(favoritesKey, trace)
                return@onPreviewKeyEvent true
            }
            if (!down && (focusedRow == favoritesKey || focusedRow == MatrixPrefs.NOW_PLAYING_ROW)) {
                if (focusedRow == favoritesKey && nowPlaying != null) {
                    if (list.shows(MatrixPrefs.NOW_PLAYING_ROW)) {
                        val moved = nowPlayingEntry.requestFocus(FocusDirection.Up)
                        trace?.target = MatrixPrefs.NOW_PLAYING_ROW
                        trace?.result = if (moved) "moved" else "blocked"
                    } else moveToRow(MatrixPrefs.NOW_PLAYING_ROW, trace)
                } else {
                    val moved = lastTool.requestFocus(FocusDirection.Up) ||
                        (lastTool != inputsEntry && inputsEntry.requestFocus(FocusDirection.Up))
                    trace?.target = inspection.homeFocus()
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
            HomeHeader(cinema, clockProvider, locale, timeFormat, dateFormat, rowGlass, toolbarWarp, active, dockEntry, inputsEntry,
                initialFocus, favorites.isEmpty(), searchEnabled, liveTvEnabled, network, loading,
                search, liveTv, inputs, wifi, refresh, apps, settings,
                scrolling = { false },
                onTreatment = inspection?.let { detail ->
                    { path -> detail.updateHomeMaterial(tier, path, wallpaperReady, frostReady, readyGeneration) }
                },
                onToolbarFocus = { toolbarFocused = it },
                onToolFocus = { requester, label ->
                    lastTool = requester
                    movieFocus(null)
                    focusedRow = "header"
                    focusedCard.index = 0
                    inspection?.homeRow = -1
                    inspection?.homeCard = -1
                    inspection?.focusedTool = label
                })
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                val availableWidth = maxWidth
                val viewportHeight = maxHeight
                val dockWidth = MatrixLayout.cardWidth(maxWidth, columns, MatrixLayout.channelInset)
                val mediaWidth = MatrixLayout.cardWidth(maxWidth, mediaColumns, MatrixLayout.channelInset)
                if (active && tier != MatrixMaterialQuality.CHEAP) {
                    WarmNextPoster(list, contentRows, favoritesIndex, mediaWidth, availableWidth, mediaColumns)
                }
                val typography = MaterialTheme.typography
                val density = LocalDensity.current
                val favoriteGap = 20.dp
                val headingTop = 30.dp
                val headingBottom = 12.dp
                val favoriteTitle = typography.headlineLarge
                val dock = with(density) { if (dockHeight > 0) dockHeight.toDp() else dockWidth * (9f / 16f) + MatrixLayout.dockInset * 2 }
                val labels = with(density) {
                    if (favoritesTextHeight > 0) favoritesTextHeight.toDp()
                    else typography.labelMedium.lineHeight.toDp() + favoriteTitle.lineHeight.toDp() + 6.dp
                }
                val estimatedFavoritesHeight = labels + dock + favoriteGap
                val resolvedFavoritesHeight = with(density) {
                    if (favoritesContentHeight > 0) favoritesContentHeight.toDp() else estimatedFavoritesHeight
                }
                val resolvedPlaybackHeight = with(density) {
                    if (nowPlaying == null) 0.dp
                    else if (nowPlayingHeight > 0) nowPlayingHeight.toDp()
                    else 140.dp
                }
                val heroBottomGap = 32.dp
                val minHeroGap = 32.dp
                val maxHeroGap = 260.dp
                val heroTop = HomePosterLayout.heroTopSpace(
                    viewportHeight = viewportHeight,
                    favoritesHeight = resolvedFavoritesHeight,
                    playbackHeight = resolvedPlaybackHeight,
                    bottomGap = heroBottomGap,
                    minHeroGap = minHeroGap,
                    maxHeroGap = maxHeroGap,
                )
                val heroBottom = HomePosterLayout.heroBottomSpace(
                    viewportHeight = viewportHeight,
                    heroTopSpace = heroTop,
                    favoritesHeight = resolvedFavoritesHeight,
                    playbackHeight = resolvedPlaybackHeight,
                    minBottomGap = heroBottomGap,
                )
                val computedHeroTopPx = with(density) { heroTop.roundToPx() }
                SideEffect { heroTopPx = computedHeroTopPx }

                val lastRow = contentRows.lastOrNull()
                val lastRowPortrait = lastRow != null && lastRow.cards.isNotEmpty() && lastRow.cards.all { it.portrait }
                val lastRowCardWidth = if (lastRow != null) {
                    MatrixLayout.mediaWidth(mediaWidth, lastRowPortrait, availableWidth, mediaColumns)
                } else mediaWidth
                val lastRowAspect = if (lastRowPortrait) 2f / 3f else 16f / 9f
                val lastRowCaptionLines = remember(lastRow) {
                    lastRow?.cards?.maxOfOrNull { card ->
                        (if (card.metadata.replace("\n", " · ").isNotBlank()) 1 else 0) +
                            (if (card.summary.isNotBlank()) 2 else 0)
                    } ?: 0
                }
                val lastRowHeightFallback = with(density) {
                    headingTop + typography.titleLarge.lineHeight.toDp() + headingBottom +
                        MatrixLayout.focusInset * 2 +
                        lastRowCardWidth / lastRowAspect +
                        typography.bodyMedium.lineHeight.toDp() * 2 +
                        typography.bodySmall.lineHeight.toDp() * lastRowCaptionLines +
                        (if (lastRowCaptionLines > 0) 17.dp else 14.dp)
                }
                val resolvedLastRowHeight = with(density) {
                    if (lastRowHeight > 0) lastRowHeight.toDp() else lastRowHeightFallback
                }
                val listBottomPadding = if (contentRows.isEmpty()) 34.dp else maxOf(34.dp, viewportHeight - resolvedLastRowHeight)
                CompositionLocalProvider(LocalBringIntoViewSpec provides verticalReveal) {
                    LazyColumn(state = list, cacheWindow = cacheWindow, modifier = Modifier.fillMaxSize().dpadRepeatThrottle().onGloballyPositioned {
                        inspection?.homeViewportBounds = it
                    },
                        contentPadding = PaddingValues(top = 0.dp, bottom = listBottomPadding)) {
                        if (nowPlaying != null) item(key = MatrixPrefs.NOW_PLAYING_ROW, contentType = "now-playing") {
                            Box(Modifier.padding(top = heroTop)) {
                                NowPlayingRowSlot(nowPlaying, { focusedRow == MatrixPrefs.NOW_PLAYING_ROW }, nowPlayingEntry, rowGlass,
                                    Modifier.onSizeChanged { nowPlayingHeight = it.height }, scrolling = { list.isScrollInProgress }) {
                                    movieFocus(null)
                                    focusedRow = MatrixPrefs.NOW_PLAYING_ROW
                                    focusedCard.index = 0
                                    inspection?.homeRow = -2
                                    inspection?.homeCard = 0
                                }
                            }
                        }
                        item(key = favoritesKey, contentType = favoritesKey) {
                            Box(
                                (if (nowPlaying == null) Modifier.then(AtomicRowBringIntoViewElement) else Modifier)
                                    .padding(top = if (nowPlaying == null) heroTop else 0.dp, bottom = heroBottom)
                            ) {
                                Column(Modifier.onSizeChanged { favoritesContentHeight = it.height }) {
                                    val text = rememberHomeTextSection(MaterialTheme.colorScheme.onBackground)
                                    Column(Modifier.onSizeChanged { favoritesTextHeight = it.height }
                                        .padding(horizontal = MatrixLayout.homeArtworkEdge)
                                        .width(IntrinsicSize.Max)) {
                                        Text("FAVORITES · HOLD OK TO EDIT", color = text.color,
                                            style = text.style(MaterialTheme.typography.labelMedium))
                                        Box(Modifier.padding(top = 6.dp)) {
                                            FavoritesHeadingText(
                                                text = text,
                                                style = favoriteTitle,
                                                label = { if (focusedRow == favoritesKey) title else "Your favorites" },
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(favoriteGap))
                                    HomeDockGlass(rowGlass,
                                        Modifier.padding(horizontal = MatrixLayout.dockTrayInset)
                                            .heightIn(min = dockWidth * (9f / 16f) + MatrixLayout.dockInset * 2)
                                            .onSizeChanged { dockHeight = it.height },
                                        scrolling = { list.isScrollInProgress }) {
                                        MatrixFocusRow(dockState, MatrixLayout.dockInset, dockWidth, "favorites",
                                            availableWidth = availableWidth - MatrixLayout.dockTrayInset * 2,
                                            columns = columns, verticalInset = MatrixLayout.dockInset,
                                            fallback = initialFocus,
                                            resolveFallback = ::dockTargetRequester,
                                            rowRequester = dockEntry,
                                            restoreChild = false,
                                            isLastRow = contentRows.isEmpty(),
                                            cacheWindow = dockCache) { slotWidth ->
                                            itemsIndexed(favorites, key = { _, app -> app.id }, contentType = { _, _ -> "app" }) { index, app ->
                                                val itemRequester = if (index == 0) initialFocus else remember(app.id) { FocusRequester() }
                                                DisposableEffect(app.id, itemRequester) {
                                                    dockRequesters[app.id] = itemRequester
                                                    onDispose { if (dockRequesters[app.id] === itemRequester) dockRequesters.remove(app.id) }
                                                }
                                                MatrixAppCard(app, repository, slotWidth,
                                                    { name, color ->
                                                        focusedRow = favoritesKey
                                                        focusedCard.index = index
                                                        focusedFavRef.id = app.id
                                                        inspection?.homeRow = 0
                                                        inspection?.homeCard = index
                                                        movieFocus(null); focusArtwork("app:$color")
                                                        if (title != name) title = name
                                                    },
                                                    modifier = Modifier.rowFocusEdges(index, favorites.size).focusRequester(itemRequester),
                                                    onLongClick = { appHold(app) }, showTitle = false,
                                                    artworkBounds = if (inspection != null && index == 0) {
                                                        { inspection.firstFavoriteBounds = it }
                                                    } else null) { appClick(app) }
                                            }
                                            if (loading && favorites.isEmpty()) {
                                                items(columns.coerceAtLeast(4), key = { "fav-skel-$it" }, contentType = { "fav-skeleton" }) {
                                                    ShimmerPlaceholder(
                                                        modifier = Modifier.width(slotWidth).height(slotWidth * (9f / 16f)),
                                                        shape = MatrixCardDefaults.artworkShape,
                                                        minAlpha = 0.24f,
                                                        maxAlpha = 0.52f,
                                                    )
                                                }
                                            }
                                            if (!(loading && favorites.isEmpty())) item(key = editFavoritesKey, contentType = "action") {
                                                MatrixActionCard("Edit favorites", R.drawable.ic_edit_favorites, slotWidth, favoritesEdit,
                                                    modifier = Modifier.rowFocusEdges(favorites.size, favorites.size).focusRequester(editFavRequester)) {
                                                    focusedRow = favoritesKey
                                                    focusedCard.index = favorites.size
                                                    focusedFavRef.id = editFavoritesKey
                                                    inspection?.homeRow = 0
                                                    inspection?.homeCard = favorites.size
                                                    title = "Edit favorites"
                                                    movieFocus(null); focusArtwork("")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (contentRows.isEmpty()) item(key = "status", contentType = "status") {
                            if (loading) {
                                val skelAlpha = rememberShimmerAlpha(minAlpha = 0.22f, maxAlpha = 0.48f)
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = MatrixLayout.channelInset, vertical = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    ShimmerPlaceholder(
                                        modifier = Modifier.width(180.dp).height(18.dp),
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                                        sharedAlpha = skelAlpha,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(MatrixLayout.gap)) {
                                        repeat(columns.coerceAtLeast(4)) {
                                            ShimmerPlaceholder(
                                                modifier = Modifier.width(mediaWidth).height(mediaWidth * (9f / 16f)),
                                                shape = MatrixCardDefaults.artworkShape,
                                                sharedAlpha = skelAlpha,
                                            )
                                        }
                                    }
                                }
                            } else {
                                val text = rememberHomeTextSection(MaterialTheme.colorScheme.onBackground)
                                Text(snapshot.status, Modifier.padding(48.dp),
                                    color = text.color, style = text.style(MaterialTheme.typography.bodyMedium))
                            }
                        }
                        itemsIndexed(contentRows, key = { _, row -> row.id }, contentType = { _, _ -> "channel" }) { rowIndex, row ->
                            val isLast = rowIndex == contentRows.lastIndex
                            if (active && row.id == firstPlayableRow && (focusedRow == favoritesKey || focusedRow == row.id)) {
                                KeepEntryChannelPlaced(inspection)
                            }
                            MatrixChannelRow(row, mediaWidth, availableWidth, viewportHeight, mediaColumns,
                                "channel-${rowIndex + 1}", backRow, backToken,
                                scrolling = { list.isScrollInProgress },
                                isFirstRow = rowIndex == 0,
                                headingTop = headingTop,
                                headingBottom = headingBottom,
                                isLastRow = isLast,
                                onRowHeight = if (isLast) { height -> lastRowHeight = height } else null,
                                onFocus = { index, card ->
                                    focusedRow = row.id
                                    focusedCard.index = index
                                    inspection?.homeRow = rowIndex + 1
                                    inspection?.homeCard = index
                                    if (card.isSeeAllCard()) {
                                        movieFocus(null)
                                        focusArtwork("")
                                    } else {
                                        movieFocus(card)
                                        focusArtwork(card.image)
                                    }
                                },
                                click = mediaClick, hold = { mediaHold(row, it) }, backHandled = { backRow = "" })
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(active, homeRequest, favorites.isNotEmpty(), loading) {
        // Home may arrive while a settings dialog still covers this retained
        // composition. Consume it only after Home becomes active.
        if (active && (handledHomeRequest != homeRequest ||
                (!hadFavorites && favorites.isNotEmpty() && (focusedRow == favoritesKey || focusedRow == "header")))) {
            if (resetHome()) handledHomeRequest = homeRequest
        } else if (active && loading && favorites.isEmpty()) {
            // Cold start has no app list yet. Edit favorites is hidden until that list arrives.
            focusedFavRef.id = null
            title = "Your favorites"
            if (focusedRow == favoritesKey) inputsEntry.requestFocus()
        } else if (active && !loading && favorites.isEmpty() && focusedRow == "header") {
            editFavRequester.requestFocus()
        }
        hadFavorites = favorites.isNotEmpty()
    }
}

/** Keep just the first usable channel available during the Favorites handoff. */
@Composable
private fun KeepEntryChannelPlaced(inspection: MatrixUiInspection?) {
    val container = LocalPinnableContainer.current ?: return
    DisposableEffect(container, inspection) {
        val pin = container.pin()
        inspection?.entryChannelPinned = true
        onDispose {
            pin.release()
            inspection?.entryChannelPinned = false
        }
    }
}

@Composable
private fun NowPlayingRowSlot(
    nowPlaying: NowPlayingItem,
    isFocused: () -> Boolean,
    entry: FocusRequester,
    path: HeaderTreatment,
    modifier: Modifier,
    scrolling: () -> Boolean,
    onFocus: () -> Unit,
) {
    NowPlayingCard(nowPlaying, isFocused(), entry, path, modifier, scrolling = scrolling, onFocus = onFocus)
}

@Composable
private fun FavoritesHeadingText(text: HomeTextSection, style: androidx.compose.ui.text.TextStyle, label: () -> String) {
    Text(label(), style = text.style(style), color = text.color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Ensures scrolling to any card inside a channel row brings the full heading and focus row in atomically. */
private class AtomicRowBringIntoViewNode :
    Modifier.Node(),
    BringIntoViewModifierNode,
    LayoutAwareModifierNode {
    private var coordinates: LayoutCoordinates? = null

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }

    override suspend fun bringIntoView(
        childCoordinates: LayoutCoordinates,
        boundsProvider: () -> Rect?,
    ) {
        if (!isAttached) return
        bringIntoView {
            coordinates?.takeIf { it.isAttached }?.let { coords ->
                Rect(Offset.Zero, coords.size.toSize())
            }
        }
    }
}

private object AtomicRowBringIntoViewElement : ModifierNodeElement<AtomicRowBringIntoViewNode>() {
    override fun create() = AtomicRowBringIntoViewNode()
    override fun update(node: AtomicRowBringIntoViewNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "atomicRowBringIntoView"
    }
    override fun equals(other: Any?) = other === this
    override fun hashCode() = System.identityHashCode(this)
}

internal fun nextPoster(rows: List<MediaRow>, lastVisible: Int, favoritesIndex: Int): MediaCard? {
    if (lastVisible < favoritesIndex) return null
    return rows.getOrNull(lastVisible - favoritesIndex)?.cards?.firstOrNull()
        ?.takeIf { !it.isSeeAllCard() && it.image.channelArt() != null }
}

/** Warm only the next poster from local storage. Never start speculative network traffic. */
@Composable
private fun WarmNextPoster(list: LazyListState, rows: List<MediaRow>, favoritesIndex: Int,
                           width: Dp, available: Dp, columns: Int) {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val density = LocalDensity.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val state by lifecycle.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    if (!state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || rows.isEmpty()) return
    LaunchedEffect(list, rows, favoritesIndex, density, width, available, columns) {
        snapshotFlow {
            if (list.isScrollInProgress) null else list.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        }.collectLatest { last ->
            val card = nextPoster(rows, last ?: return@collectLatest, favoritesIndex) ?: return@collectLatest
            delay(240)
            val w = with(density) { MatrixLayout.mediaWidth(width, card.portrait, available, columns).roundToPx() }
            if (w <= 0) return@collectLatest
            val h = (w * if (card.portrait) 1.5f else 9f / 16f).toInt().coerceAtLeast(1)
            val loader = context.imageLoader
            val cacheKey = coil.memory.MemoryCache.Key(card.image)
            if (loader.memoryCache?.get(cacheKey) != null) return@collectLatest
            loader.enqueue(ImageRequest.Builder(context).data(card.image).size(w, h)
                .memoryCacheKey(cacheKey)
                .allowRgb565(true).networkCachePolicy(CachePolicy.DISABLED).build())
        }
    }
}

@Composable
private fun MatrixChannelRow(row: MediaRow, width: Dp, availableWidth: Dp, viewportHeight: Dp, columns: Int,
                             rowKey: String, backRow: String, backToken: Int, scrolling: () -> Boolean,
                             isFirstRow: Boolean, headingTop: Dp, headingBottom: Dp, isLastRow: Boolean,
                             onRowHeight: ((Int) -> Unit)?,
                             onFocus: (Int, MediaCard) -> Unit, click: (MediaCard) -> Unit, hold: (MediaCard) -> Unit, backHandled: () -> Unit) {
    val portraitOnly = remember(row.cards) { row.cards.isNotEmpty() && row.cards.all { it.portrait } }
    val captionReserve = remember(row.cards) { homeRowCaptionReserve(row.cards) }
    val reserveMeta = captionReserve.first
    val reserveSummary = captionReserve.second
    val preferred = MatrixLayout.mediaWidth(width, portraitOnly, availableWidth, columns)
    val rowCache = remember {
        LazyLayoutCacheWindow(aheadFraction = .25f, behindFraction = .25f, isNonScrollCachingEnabled = false)
    }
    val captions = rememberHomeCaptionStyles()
    val state = rememberLazyListState()
    val first = remember { FocusRequester() }
    val retained = remember { FocusRequester() }
    var focusedId by rememberSaveable(row.id) { mutableStateOf<String?>(null) }
    val ids = remember(row.cards) { row.cards.map { it.id } }
    val retainedId = ids.getOrNull(matrixRestoreIndex(ids, focusedId))
    val inspection = LocalMatrixUiInspection.current
    val rowScrolling = remember(scrolling, state) { { scrolling() || state.isScrollInProgress } }
    var loadingCards by remember(row.id) { mutableIntStateOf(0) }
    val rowShimmer = rememberShimmerAlpha(minAlpha = 0.20f, maxAlpha = 0.44f, enabled = loadingCards > 0)
    val rowShimmerReader = rememberUpdatedState(rowShimmer)
    val readRowShimmer = remember { { rowShimmerReader.value } }
    val onLoadingChanged = remember(row.id) {
        { loading: Boolean -> loadingCards = (loadingCards + if (loading) 1 else -1).coerceAtLeast(0) }
    }
    var measuredHeadingHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val fallbackHeadingHeight = headingTop + with(density) { MaterialTheme.typography.titleLarge.lineHeight.toDp() } + headingBottom
    val reservedHeadingPx = with(density) { fallbackHeadingHeight.roundToPx() }
    val resolvedHeadingHeight = if (measuredHeadingHeight > 0) with(density) { measuredHeadingHeight.toDp() } else fallbackHeadingHeight
    val rowViewportHeight = HomePosterLayout.rowSafeViewport(viewportHeight, resolvedHeadingHeight)
    val rowModifier = (if (onRowHeight != null) Modifier.onSizeChanged { onRowHeight(it.height) } else Modifier)
        .then(AtomicRowBringIntoViewElement)
    Column(rowModifier) {
        val text = rememberHomeTextSection(MaterialTheme.colorScheme.onBackground)
        Box(Modifier.onSizeChanged {
            // A single-line heading usually matches its reservation. Avoid invalidating the entire row.
            measuredHeadingHeight = if (it.height == reservedHeadingPx) 0 else it.height
        }
            .padding(horizontal = MatrixLayout.homeArtworkEdge)
            .padding(top = headingTop, bottom = headingBottom)) {
            val observe = if (isFirstRow) Modifier.onGloballyPositioned {
                inspection?.firstChannelHeading = it
            } else Modifier
            Text(row.title, observe,
                style = text.style(MaterialTheme.typography.titleLarge), color = text.color)
        }
        MatrixFocusRow(state, MatrixLayout.channelInset, preferred, rowKey, availableWidth, columns = if (portraitOnly) null else columns,
            fallback = if (ids.isNotEmpty()) retained else FocusRequester.Default,
            isLastRow = isLastRow,
            cacheWindow = rowCache) { slotWidth ->
            itemsIndexed(row.cards, key = { _, card -> card.id }, contentType = { _, _ -> "media" }) { index, card ->
                val isRetained = card.id == retainedId
                val bounds = remember(inspection, card.id) { inspection?.let { MatrixHomeCardBounds() } }
                if (isFirstRow && index == 0 && inspection != null) {
                    DisposableEffect(bounds) {
                        inspection.firstChannelCard = bounds
                        onDispose { if (inspection.firstChannelCard === bounds) inspection.firstChannelCard = null }
                    }
                }
                val isSeeAll = card.isSeeAllCard()
                MatrixMediaCard(card, slotWidth, {
                    focusedId = card.id
                    inspection?.focusedChannelCard = bounds
                    onFocus(index, card)
                }, modifier = (if (index == 0) Modifier.focusRequester(first) else Modifier)
                    .rowFocusEdges(index, row.cards.lastIndex)
                    .then(if (isRetained) Modifier.focusRequester(retained) else Modifier),
                    artworkWidth = if (portraitOnly) slotWidth else MatrixLayout.mediaWidth(slotWidth, card.portrait, availableWidth, columns),
                    onLongClick = if (isSeeAll) null else ({ hold(card) }),
                    reserveMetaLine = reserveMeta,
                    reserveSummaryLine = reserveSummary,
                    shimmerAlpha = readRowShimmer,
                    onLoadingChanged = onLoadingChanged,
                    home = remember(rowViewportHeight, rowScrolling, bounds, captions) {
                        HomeMediaCardLayout(rowViewportHeight, { null }, rowScrolling, captions, bounds)
                    }) { click(card) }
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
private fun HomeHeader(cinema: MediaCard?, clockProvider: () -> LocalDateTime, locale: Locale, timeFormat: DateTimeFormatter, dateFormat: DateTimeFormatter,
                       path: HeaderTreatment, warpBackend: ToolbarWarpBackend?, active: Boolean, dockEntry: FocusRequester,
                       inputsEntry: FocusRequester, initialFocus: FocusRequester, emptyDock: Boolean, searchEnabled: Boolean,
                       liveTvEnabled: Boolean,
                       network: NetworkState, loading: Boolean, search: () -> Unit, liveTv: () -> Unit, inputs: () -> Unit, wifi: () -> Unit,
                       refresh: () -> Unit, apps: () -> Unit, settings: () -> Unit, scrolling: () -> Boolean,
                       onTreatment: ((HeaderTreatment) -> Unit)?,
                       onToolbarFocus: (Boolean) -> Unit,
                       onToolFocus: (FocusRequester, String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 34.dp, start = 48.dp, end = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val text = rememberHomeTextSection(MaterialTheme.colorScheme.onBackground)
        Box(Modifier.weight(1f)) {
            val heading: @Composable (MediaCard?) -> Unit = { title ->
                if (title != null) CinemaHeading(title, text)
                else Column(Modifier.width(IntrinsicSize.Max)) {
                    Text("WELCOME HOME", color = text.color, style = text.style(MaterialTheme.typography.labelLarge),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    HomeClockText(clockProvider, timeFormat, dateFormat, locale, text)
                }
            }
            if (LocalMatrixCapabilities.current.transitions) {
                androidx.compose.animation.Crossfade(targetState = cinema,
                    animationSpec = androidx.compose.animation.core.tween(380), label = "Home title",
                    content = heading)
            } else heading(cinema)
        }
        HomeChrome(path, scrolling = scrolling, warpBackend = warpBackend, active = active, onTreatment = onTreatment) { chrome ->
            Row(Modifier.padding(8.dp)
                .onFocusChanged { onToolbarFocus(it.hasFocus) }
                .focusProperties {
                    onExit = {
                        if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right ||
                            requestedFocusDirection == FocusDirection.Up) cancelFocusChange()
                    }
                }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (searchEnabled) Tool(R.drawable.ic_search, "Search", search, dockEntry, chrome, onToolFocus)
                if (liveTvEnabled) Tool(R.drawable.ic_live_tv, "Live TV", liveTv, dockEntry, chrome, onToolFocus)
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
private fun HomeClockText(
    clockProvider: () -> LocalDateTime,
    timeFormat: DateTimeFormatter,
    dateFormat: DateTimeFormatter,
    locale: Locale,
    text: HomeTextSection,
) {
    val now = clockProvider()
    Text(now.format(timeFormat), color = text.color, style = text.style(MaterialTheme.typography.displayMedium),
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(now.format(dateFormat).uppercase(locale), color = text.color, style = text.style(MaterialTheme.typography.bodyMedium),
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Tool(icon: Int, label: String, click: () -> Unit, dockEntry: FocusRequester,
                 chrome: HomeGlassPolicy.ChromeTone, onFocus: (FocusRequester, String) -> Unit, modifier: Modifier = Modifier,
                 requester: FocusRequester = remember { FocusRequester() }, connected: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val labelStyle = MaterialTheme.typography.labelMedium
    val labelHeight = with(LocalDensity.current) { (labelStyle.lineHeight.toDp() + 5.dp).coerceAtLeast(25.dp) }
    Column(Modifier.width(MatrixControlStyle.toolbarSlotWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        MatrixIconButton(icon, label, click, modifier = modifier.glassTarget().focusRequester(requester).focusProperties { down = dockEntry }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus(requester, label)
            }, contentAlpha = if (connected || focused) 1f else HomeGlassPolicy.glyphAlpha, chrome = chrome, quickAction = true)
        Box(Modifier.fillMaxWidth().height(labelHeight).padding(top = 5.dp), contentAlignment = Alignment.TopCenter) {
            Text(label, Modifier.clearAndSetSemantics {}, color = Color(chrome.foreground), style = labelStyle,
                fontWeight = if (focused) androidx.compose.ui.text.font.FontWeight.Bold else labelStyle.fontWeight,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

