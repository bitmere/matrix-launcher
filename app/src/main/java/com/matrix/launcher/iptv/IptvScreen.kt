@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.matrix.launcher

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.matrix.launcher.core.IptvEpg
import com.matrix.launcher.core.IptvPlaylist
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * DTH-style Live TV browser with always-reachable top Source, Filter, and Category strips.
 *
 * Designed for deterministic Android TV D-pad navigation:
 * Row 1: Header + Search + Sort + Refresh + Manage Sources
 * Row 2: Horizontal Source chips (All sources / individual playlists)
 * Row 3: Horizontal Filter & Category chips (All / HD / Favorites / Recent / HTTPS only / Categories)
 * Grid:  Full-width dense 2-column channel list with streaming XMLTV EPG "Now playing" progress bars.
 */
@Composable
internal fun IptvScreen(
    repository: IptvRepository,
    back: () -> Unit,
    openSources: () -> Unit,
    notice: (String) -> Unit,
    onPlay: (List<IptvPlaylist.Channel>, Int, Map<String, String>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptics = rememberMatrixHaptics()
    val gridCache = remember { LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .35f) }
    val gridState = rememberLazyGridState()
    val sourceRowState = rememberLazyListState()
    val filterRowState = rememberLazyListState()
    val filterFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val drawerFocus = remember { FocusRequester() }
    var filterDrawerOpen by remember { mutableStateOf(false) }
    var drawerTab by rememberSaveable { mutableStateOf("sources") }

    val enabledSources = remember { mutableStateListOf<IptvPlaylist.Source>().apply { addAll(repository.enabledSources()) } }
    val sourceNames = remember(repository) {
        repository.allSources().associate { it.id to it.name }
    }
    var activeSourceId by rememberSaveable { mutableStateOf(repository.activeSourceId) }
    val isAllEnabledSelected = activeSourceId == IptvPlaylist.ALL_ENABLED_SOURCE_ID && enabledSources.size > 1
    val activeSource = if (isAllEnabledSelected) null else {
        enabledSources.firstOrNull { it.id == activeSourceId } ?: enabledSources.firstOrNull()
    }

    var loadResult by remember { mutableStateOf<IptvLoadResult?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedGroup by rememberSaveable { mutableStateOf("") }
    var favoriteUrls by remember { mutableStateOf(repository.favorites()) }
    var recentUrls by remember { mutableStateOf(repository.recentUrls()) }
    var sortMode by remember { mutableStateOf(repository.sortMode) }
    var hideUnplayable by remember { mutableStateOf(repository.hideUnplayable) }
    val epgEnabled = remember { repository.epgEnabled }
    var epgMap by remember { mutableStateOf(repository.currentEpg()) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var inTopControls by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    fun jumpToFilters() {
        scope.launch {
            inTopControls = true
            // Move focus out of the grid BEFORE scrolling to 0 so Compose doesn't chase a disposed item.
            if (filterRowState.firstVisibleItemIndex > 0 || filterRowState.firstVisibleItemScrollOffset > 0) {
                filterRowState.scrollToItem(0)
                withFrameNanos { }
            }
            if (!runCatching { filterFocus.requestFocus() }.getOrDefault(false)) {
                withFrameNanos { }
                runCatching { filterFocus.requestFocus() }
            }
            gridState.scrollToItem(0)
        }
    }

    LaunchedEffect(filterDrawerOpen) {
        if (filterDrawerOpen) {
            withFrameNanos { }
            runCatching { drawerFocus.requestFocus() }
        }
    }

    BackHandler {
        val scrolled = gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0
        when {
            filterDrawerOpen -> filterDrawerOpen = false
            scrolled || !inTopControls -> jumpToFilters()
            else -> back()
        }
    }

    LaunchedEffect(activeSourceId, isAllEnabledSelected, refreshToken) {
        if (enabledSources.isEmpty()) {
            loadResult = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        selectedGroup = ""
        loadResult = if (isAllEnabledSelected) {
            repository.loadAllEnabledChannels(enabledSources.toList(), forceRefresh = refreshToken > 0)
        } else {
            val target = activeSource
            if (target == null) null else repository.loadChannels(target, forceRefresh = refreshToken > 0)
        }
        loading = false
    }

    val allChannels = loadResult?.channels.orEmpty()
    // Non-blocking background EPG fetch; never delays channel list rendering.
    LaunchedEffect(allChannels, epgEnabled, refreshToken) {
        if (!epgEnabled || allChannels.isEmpty()) {
            if (!epgEnabled) epgMap = emptyMap()
            return@LaunchedEffect
        }
        val sourceIds = if (isAllEnabledSelected) enabledSources.map { it.id } else listOfNotNull(activeSource?.id)
        val loaded = repository.loadEpgForChannels(allChannels, sourceIds, forceRefresh = refreshToken > 0)
        if (loaded.isNotEmpty()) epgMap = loaded
    }

    val groups = remember(allChannels) { IptvPlaylist.groups(allChannels) }
    val hdCount = remember(allChannels) { allChannels.count { it.isHd } }
    val unplayableCount = remember(allChannels) { allChannels.count { it.geoBlocked || it.isCleartextHttp } }
    val filtered = remember(allChannels, query, selectedGroup, favoriteUrls, recentUrls, sortMode, hideUnplayable) {
        if (selectedGroup == IptvPlaylist.RECENT_GROUP_FILTER) {
            val base = IptvPlaylist.recentChannels(allChannels, recentUrls)
            if (query.isBlank() && !hideUnplayable) base
            else IptvPlaylist.filter(base, query, "", favoriteUrls, sortMode, hideUnplayable, hideUnplayable)
        } else {
            IptvPlaylist.filter(
                allChannels,
                query,
                selectedGroup,
                favoriteUrls,
                sortMode,
                hideUnplayable,
                hideUnplayable,
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == KeyEvent.ACTION_DOWN) {
                    when (native.keyCode) {
                        KeyEvent.KEYCODE_MENU -> { filterDrawerOpen = !filterDrawerOpen; true }
                        KeyEvent.KEYCODE_SEARCH -> { filterDrawerOpen = false; runCatching { searchFocus.requestFocus() }; true }
                        else -> false
                    }
                } else false
            }
    ) {
        // Row 1: Compact DTH header + Search + Sort + Refresh + Manage Sources
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MatrixLayout.focusInset, vertical = 8.dp)
                .onFocusChanged { if (it.hasFocus) inTopControls = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MatrixIconButton(
                icon = R.drawable.ic_matrix_back,
                label = "Back",
                onClick = back,
                compact = true,
            )
            Text(
                "Live TV",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.padding(end = 4.dp),
            )
            MatrixTextEntry(
                label = "Search channels",
                value = query,
                changed = { query = it },
                focus = searchFocus,
                modifier = Modifier.weight(1f),
                compact = true,
                showLabel = false,
                placeholder = "Search channels…",
                next = { scope.launch { gridState.animateScrollToItem(0) } },
            )
            MatrixButton(
                onClick = { filterDrawerOpen = !filterDrawerOpen },
                compact = true,
                role = if (filterDrawerOpen) MatrixControlRole.Commit else MatrixControlRole.Action,
            ) { Text("Filters") }
            MatrixButton(
                onClick = {
                    val next = sortMode.next()
                    sortMode = next
                    repository.sortMode = next
                    scope.launch { gridState.scrollToItem(0) }
                },
                compact = true,
                role = if (sortMode == IptvPlaylist.SortMode.CLARITY) MatrixControlRole.Commit else MatrixControlRole.Action,
            ) { Text("Sort: ${sortMode.label}") }
            MatrixButton(
                onClick = { if (!loading && enabledSources.isNotEmpty()) refreshToken++ },
                compact = true,
            ) { Text(if (loading) "Loading…" else "Refresh") }
            MatrixButton(
                onClick = openSources,
                compact = true,
                role = MatrixControlRole.Action,
            ) { Text("Sources (${enabledSources.size})") }
        }

        // Row 2: Always-reachable horizontal Source strip
        if (enabledSources.isNotEmpty()) {
            LazyRow(
                state = sourceRowState,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.hasFocus) inTopControls = true }
                    .matrixHorizontalScrollEdges({ sourceRowState.canScrollBackward }, { sourceRowState.canScrollForward }),
                contentPadding = PaddingValues(horizontal = MatrixLayout.focusInset, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (enabledSources.size > 1) {
                    item(key = "src-all") {
                        MatrixButton(
                            onClick = {
                                repository.activeSourceId = IptvPlaylist.ALL_ENABLED_SOURCE_ID
                                activeSourceId = IptvPlaylist.ALL_ENABLED_SOURCE_ID
                                scope.launch { gridState.scrollToItem(0) }
                            },
                            compact = true,
                            role = if (isAllEnabledSelected) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                        ) { Text("All sources (${enabledSources.size})") }
                    }
                }
                items(enabledSources, key = { "src:${it.id}" }, contentType = { "source-chip" }) { source ->
                    MatrixButton(
                        onClick = {
                            repository.activeSourceId = source.id
                            activeSourceId = source.id
                            scope.launch { gridState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (!isAllEnabledSelected && activeSource?.id == source.id) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                    ) { Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }

        // Row 3: Always-reachable horizontal Filter + Category strip (never buried at bottom)
        LazyRow(
            state = filterRowState,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 2.dp)
                .onFocusChanged { if (it.hasFocus) inTopControls = true }
                .matrixHorizontalScrollEdges({ filterRowState.canScrollBackward }, { filterRowState.canScrollForward }),
            contentPadding = PaddingValues(horizontal = MatrixLayout.focusInset, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "flt-all") {
                MatrixButton(
                    onClick = {
                        selectedGroup = ""
                        scope.launch { gridState.scrollToItem(0) }
                    },
                    modifier = Modifier.focusRequester(filterFocus),
                    compact = true,
                    role = if (selectedGroup.isEmpty()) MatrixControlRole.Commit else MatrixControlRole.Option,
                ) { Text("All channels") }
            }
            if (hdCount > 0) {
                item(key = "flt-hd") {
                    MatrixButton(
                        onClick = {
                            selectedGroup = IptvPlaylist.HD_GROUP_FILTER
                            scope.launch { gridState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (selectedGroup == IptvPlaylist.HD_GROUP_FILTER) MatrixControlRole.Commit else MatrixControlRole.Option,
                    ) { Text("HD / 1080p+ ($hdCount)") }
                }
            }
            if (favoriteUrls.isNotEmpty()) {
                item(key = "flt-fav") {
                    MatrixButton(
                        onClick = {
                            selectedGroup = IptvPlaylist.FAVORITES_GROUP_FILTER
                            scope.launch { gridState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (selectedGroup == IptvPlaylist.FAVORITES_GROUP_FILTER) MatrixControlRole.Commit else MatrixControlRole.Option,
                    ) { Text("Favorites (${favoriteUrls.size})") }
                }
            }
            if (recentUrls.isNotEmpty()) {
                item(key = "flt-recent") {
                    MatrixButton(
                        onClick = {
                            selectedGroup = IptvPlaylist.RECENT_GROUP_FILTER
                            scope.launch { gridState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (selectedGroup == IptvPlaylist.RECENT_GROUP_FILTER) MatrixControlRole.Commit else MatrixControlRole.Option,
                    ) { Text("Recent") }
                }
            }
            if (unplayableCount > 0) {
                item(key = "flt-https") {
                    MatrixButton(
                        onClick = {
                            hideUnplayable = !hideUnplayable
                            repository.hideUnplayable = hideUnplayable
                            scope.launch { gridState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (hideUnplayable) MatrixControlRole.Commit else MatrixControlRole.Option,
                    ) { Text(if (hideUnplayable) "HTTPS only: ON" else "HTTPS only") }
                }
            }
            items(groups, key = { "grp:$it" }, contentType = { "group-chip" }) { grp ->
                MatrixButton(
                    onClick = {
                        selectedGroup = grp
                        scope.launch { gridState.scrollToItem(0) }
                    },
                    compact = true,
                    role = if (selectedGroup.equals(grp, ignoreCase = true)) MatrixControlRole.Commit else MatrixControlRole.Option,
                ) { Text(grp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }

        // Concise status strip
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MatrixLayout.focusInset, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val loaded = loadResult
            val statusText = when {
                enabledSources.isEmpty() -> "No IPTV sources enabled. Select Manage sources to turn on playlists."
                loaded != null -> {
                    val header = if (isAllEnabledSelected) "All sources" else activeSource?.name.orEmpty()
                    val shown = if (filtered.size != allChannels.size) "Showing ${filtered.size} of ${allChannels.size}" else loaded.status
                    val epgTag = if (epgEnabled && epgMap.isNotEmpty()) " · Guide live" else ""
                    "$header · $shown$epgTag"
                }
                else -> "Loading ${if (isAllEnabledSelected) "${enabledSources.size} sources" else activeSource?.name.orEmpty()}…"
            }
            Text(
                statusText,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (allChannels.isNotEmpty()) {
                Text(
                    "Left edge or Menu: Filters · Hold OK: Favorite",
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }

        val feedState = remember(loading, enabledSources.size, loadResult?.status, allChannels, filtered) {
            deriveIptvFeedState(
                loading = loading,
                hasEnabledSources = enabledSources.isNotEmpty(),
                loadError = if (allChannels.isEmpty()) loadResult?.status.orEmpty() else "",
                allChannels = allChannels,
                filteredChannels = filtered,
            )
        }
        // Key Crossfade only on state kind so typing in Search never flickers the live grid.
        val feedKind = when (feedState) {
            is IptvFeedState.Loading -> "loading"
            is IptvFeedState.Error -> "error"
            is IptvFeedState.Empty -> "empty"
            is IptvFeedState.Content -> "content"
        }
        // Full-width dense 2-column channel grid with smooth Crossfade + shimmer skeleton
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = MatrixLayout.focusInset)) {
            MatrixScrollViewport(Modifier.fillMaxSize()) {
                MatrixStateCrossfade(
                    targetState = feedKind,
                    modifier = Modifier.fillMaxSize(),
                    label = "iptvFeedState",
                ) { kind ->
                when (kind) {
                    "loading" -> {
                        val skelAlpha = rememberShimmerAlpha()
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            userScrollEnabled = false,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp, start = 2.dp, end = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(12, key = { "iptv-skel-$it" }, contentType = { "channel-skeleton" }) {
                                ShimmerPlaceholder(
                                    modifier = Modifier.fillMaxWidth().height(64.dp),
                                    shape = MatrixCardDefaults.artworkShape,
                                    sharedAlpha = skelAlpha,
                                )
                            }
                        }
                    }
                    "error" -> {
                        val errMsg = (feedState as? IptvFeedState.Error)?.message ?: loadResult?.status.orEmpty()
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    errMsg,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    MatrixButton(onClick = { haptics.tick(); refreshToken++ }, role = MatrixControlRole.Commit) { Text("Retry") }
                                    MatrixButton(onClick = openSources, role = MatrixControlRole.Action) { Text("Manage sources") }
                                }
                            }
                        }
                    }
                    "empty" -> {
                        val isFilteredEmpty = (feedState as? IptvFeedState.Empty)?.filtered ?: allChannels.isNotEmpty()
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    if (!isFilteredEmpty) "No channels loaded from this source."
                                    else "No channels match your filter.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (query.isNotBlank() || selectedGroup.isNotBlank() || hideUnplayable) {
                                        MatrixButton(onClick = {
                                            haptics.tick()
                                            query = ""
                                            selectedGroup = ""
                                            hideUnplayable = false
                                            repository.hideUnplayable = false
                                        }) { Text("Clear filters") }
                                    }
                                    MatrixButton(onClick = openSources, role = MatrixControlRole.Action) { Text("Manage sources") }
                                }
                            }
                        }
                    }
                    else -> {
                        val visibleChannels = filtered
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            state = gridState,
                            cacheWindow = gridCache,
                            modifier = Modifier
                                .fillMaxSize()
                                .onFocusChanged { if (it.hasFocus) inTopControls = false }
                                .matrixScrollEdges({ gridState.canScrollBackward }, { gridState.canScrollForward }),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp, start = 2.dp, end = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(visibleChannels, key = { _, ch -> ch.id }, contentType = { _, _ -> "channel" }) { index, channel ->
                                val isFav = channel.streamUrl in favoriteUrls
                                val sourceLabel = sourceNames[channel.sourceId]
                                val metaLine = if (isAllEnabledSelected && !sourceLabel.isNullOrBlank() &&
                                    !sourceLabel.equals(channel.group, ignoreCase = true)
                                ) {
                                    "${channel.group} · $sourceLabel"
                                } else {
                                    channel.group
                                }
                                val nowProg = remember(epgMap, channel.id, nowMs / 60_000L) {
                                    if (epgMap.isEmpty()) null else IptvEpg.lookup(epgMap, channel, nowMs)?.now
                                }
                                val hasEpgTitle = nowProg != null && nowProg.title.isNotBlank()
                                var rowFocused by remember { mutableStateOf(false) }

                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(MatrixCardDefaults.artworkShape)
                                        .background(Color.White.copy(alpha = 0.045f))
                                ) {
                                    MatrixButton(
                                        onClick = {
                                            repository.recordRecent(channel.streamUrl)
                                            recentUrls = repository.recentUrls()
                                            onPlay(filtered, index, sourceNames)
                                        },
                                        onLongClick = {
                                            val added = repository.toggleFavorite(channel)
                                            favoriteUrls = repository.favorites()
                                            notice(
                                                if (added) "Added ${channel.displayName} to Live TV favorites"
                                                else "Removed ${channel.displayName} from Live TV favorites"
                                            )
                                        },
                                        menuRow = true,
                                        compact = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onPreviewKeyEvent { event ->
                                                val native = event.nativeKeyEvent
                                                if (index % 2 == 0 && native.action == KeyEvent.ACTION_DOWN && native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                                                    filterDrawerOpen = true
                                                    true
                                                } else false
                                            }
                                            .onFocusChanged { rowFocused = it.isFocused },
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Text(
                                                if (channel.channelNumber.isNotBlank()) "#${channel.channelNumber}" else "${index + 1}",
                                                Modifier.widthIn(min = 34.dp),
                                                color = LocalContentColor.current.copy(alpha = if (rowFocused) 0.72f else 0.58f),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                            )
                                            Box(
                                                Modifier
                                                    .size(48.dp, 34.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(if (rowFocused) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.09f)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                var logoLoaded by remember(channel.logoUrl) { mutableStateOf(false) }
                                                if (!logoLoaded) {
                                                    val monogram = remember(channel.displayName) {
                                                        channel.displayName.filter { it.isLetterOrDigit() }.take(2).uppercase().ifEmpty { "TV" }
                                                    }
                                                    Text(
                                                        monogram,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Medium,
                                                        color = LocalContentColor.current.copy(alpha = 0.72f),
                                                    )
                                                }
                                                if (channel.logoUrl.isNotBlank()) {
                                                    val logoReq = remember(context, channel.logoUrl) {
                                                        ImageRequest.Builder(context)
                                                            .data(channel.logoUrl)
                                                            .size(96, 68)
                                                            .allowRgb565(true)
                                                            .crossfade(false)
                                                            .build()
                                                    }
                                                    AsyncImage(
                                                        model = logoReq,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Fit,
                                                        onSuccess = { logoLoaded = true },
                                                        modifier = Modifier.fillMaxSize().padding(2.dp),
                                                    )
                                                }
                                            }
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    Text(
                                                        channel.displayName,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                    if (hasEpgTitle) {
                                                        ChannelStatusPills(channel, rowFocused)
                                                    }
                                                }
                                                if (hasEpgTitle) {
                                                    Text(
                                                        nowProg.title,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = LocalContentColor.current.copy(alpha = if (rowFocused) 0.78f else 0.72f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    val progress = nowProg.progressAt(nowMs)
                                                    if (progress > 0f) {
                                                        Box(
                                                            Modifier
                                                                .fillMaxWidth()
                                                                .height(2.dp)
                                                                .clip(RoundedCornerShape(1.dp))
                                                                .background(if (rowFocused) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.14f))
                                                        ) {
                                                            Box(
                                                                Modifier
                                                                    .fillMaxHeight()
                                                                    .fillMaxWidth(progress)
                                                                    .background(if (rowFocused) MatrixColors.HdProgressLight else MatrixColors.HdProgressDark)
                                                            )
                                                        }
                                                    }
                                                } else {
                                                    // Place badges on line 2 when EPG is absent so long channel names never truncate.
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    ) {
                                                        ChannelStatusPills(channel, rowFocused)
                                                        Text(
                                                            metaLine,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = LocalContentColor.current.copy(alpha = if (rowFocused) 0.70f else 0.64f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false),
                                                        )
                                                    }
                                                }
                                            }
                                            if (isFav) {
                                                Text(
                                                    "★",
                                                    color = if (rowFocused) MatrixColors.FavoriteGoldLight else MaterialTheme.colorScheme.primary,
                                                    style = MaterialTheme.typography.titleSmall,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }

    // Dim background behind the slide-over drawer so underlying pills never bleed through.
    AnimatedVisibility(
        visible = filterDrawerOpen,
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(120)),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)))
    }

    // Tabbed slide-over Filter & Source drawer (zero permanent grid clutter; 1 press from row 100!)
    AnimatedVisibility(
        visible = filterDrawerOpen,
        enter = slideInHorizontally(tween(180)) { -it } + fadeIn(tween(140)),
        exit = slideOutHorizontally(tween(150)) { -it } + fadeOut(tween(120)),
        modifier = Modifier.align(Alignment.CenterStart),
    ) {
        Column(
            Modifier
                .fillMaxHeight()
                .width(340.dp)
                .background(MatrixColors.OverlayBrowseDrawer)
                .border(1.dp, Color.White.copy(alpha = 0.16f))
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Browse & Filter", color = Color.White, style = MaterialTheme.typography.titleMedium)
                MatrixButton(onClick = { filterDrawerOpen = false }, compact = true, role = MatrixControlRole.Secondary) { Text("Close") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val tabs = listOf("sources" to "Sources", "filters" to "Filters", "categories" to "Groups")
                tabs.forEachIndexed { idx, (key, label) ->
                    MatrixButton(
                        onClick = { drawerTab = key },
                        compact = true,
                        modifier = if (idx == 0) Modifier.focusRequester(drawerFocus) else Modifier,
                        role = if (drawerTab == key) MatrixControlRole.Commit else MatrixControlRole.Option,
                    ) { Text(label, maxLines = 1) }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                when (drawerTab) {
                    "sources" -> {
                        if (enabledSources.size > 1) {
                            item(key = "drw-src-all", contentType = "drw") {
                                MatrixButton(
                                    onClick = {
                                        repository.activeSourceId = IptvPlaylist.ALL_ENABLED_SOURCE_ID
                                        activeSourceId = IptvPlaylist.ALL_ENABLED_SOURCE_ID
                                        filterDrawerOpen = false
                                        scope.launch { gridState.scrollToItem(0) }
                                    },
                                    menuRow = true,
                                    compact = true,
                                    role = if (isAllEnabledSelected) MatrixControlRole.Commit else MatrixControlRole.Option,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("All sources (${enabledSources.size})", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                        items(enabledSources, key = { "drw-src:${it.id}" }, contentType = { "drw" }) { source ->
                            MatrixButton(
                                onClick = {
                                    repository.activeSourceId = source.id
                                    activeSourceId = source.id
                                    filterDrawerOpen = false
                                    scope.launch { gridState.scrollToItem(0) }
                                },
                                menuRow = true,
                                compact = true,
                                role = if (!isAllEnabledSelected && activeSource?.id == source.id) MatrixControlRole.Commit else MatrixControlRole.Option,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    "filters" -> {
                        item(key = "drw-flt-all", contentType = "drw") {
                            MatrixButton(
                                onClick = { selectedGroup = ""; filterDrawerOpen = false; scope.launch { gridState.scrollToItem(0) } },
                                menuRow = true, compact = true,
                                role = if (selectedGroup.isEmpty()) MatrixControlRole.Commit else MatrixControlRole.Option,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("All channels") }
                        }
                        if (hdCount > 0) item(key = "drw-flt-hd", contentType = "drw") {
                            MatrixButton(
                                onClick = { selectedGroup = IptvPlaylist.HD_GROUP_FILTER; filterDrawerOpen = false; scope.launch { gridState.scrollToItem(0) } },
                                menuRow = true, compact = true,
                                role = if (selectedGroup == IptvPlaylist.HD_GROUP_FILTER) MatrixControlRole.Commit else MatrixControlRole.Option,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("HD / 1080p+ ($hdCount)") }
                        }
                        if (favoriteUrls.isNotEmpty()) item(key = "drw-flt-fav", contentType = "drw") {
                            MatrixButton(
                                onClick = { selectedGroup = IptvPlaylist.FAVORITES_GROUP_FILTER; filterDrawerOpen = false; scope.launch { gridState.scrollToItem(0) } },
                                menuRow = true, compact = true,
                                role = if (selectedGroup == IptvPlaylist.FAVORITES_GROUP_FILTER) MatrixControlRole.Commit else MatrixControlRole.Option,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Favorites (${favoriteUrls.size})") }
                        }
                        if (recentUrls.isNotEmpty()) item(key = "drw-flt-rec", contentType = "drw") {
                            MatrixButton(
                                onClick = { selectedGroup = IptvPlaylist.RECENT_GROUP_FILTER; filterDrawerOpen = false; scope.launch { gridState.scrollToItem(0) } },
                                menuRow = true, compact = true,
                                role = if (selectedGroup == IptvPlaylist.RECENT_GROUP_FILTER) MatrixControlRole.Commit else MatrixControlRole.Option,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Recent (${recentUrls.size})") }
                        }
                        if (unplayableCount > 0) item(key = "drw-flt-https", contentType = "drw") {
                            MatrixButton(
                                onClick = {
                                    hideUnplayable = !hideUnplayable
                                    repository.hideUnplayable = hideUnplayable
                                    filterDrawerOpen = false
                                    scope.launch { gridState.scrollToItem(0) }
                                },
                                menuRow = true, compact = true,
                                role = if (hideUnplayable) MatrixControlRole.Commit else MatrixControlRole.Option,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(if (hideUnplayable) "HTTPS only: ON" else "HTTPS only") }
                        }
                    }
                    else -> {
                        items(groups, key = { "drw-grp:$it" }, contentType = { "drw" }) { grp ->
                            MatrixButton(
                                onClick = { selectedGroup = grp; filterDrawerOpen = false; scope.launch { gridState.scrollToItem(0) } },
                                menuRow = true, compact = true,
                                role = if (selectedGroup.equals(grp, ignoreCase = true)) MatrixControlRole.Commit else MatrixControlRole.Option,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(grp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun ChannelStatusPills(channel: IptvPlaylist.Channel, rowFocused: Boolean) {
    if (channel.qualityLabel.isNotBlank()) {
        val bg = when {
            rowFocused && channel.isHd -> MatrixColors.HdBgLight
            rowFocused -> Color.Black.copy(alpha = 0.10f)
            channel.isHd -> MatrixColors.HdBgDark
            else -> Color.White.copy(alpha = 0.12f)
        }
        val fg = when {
            rowFocused && channel.isHd -> MatrixColors.HdTextLight
            rowFocused -> MatrixColors.FocusedNeutralText
            channel.isHd -> MatrixColors.HdTextDark
            else -> LocalContentColor.current.copy(alpha = 0.78f)
        }
        ChannelTagPill(channel.qualityLabel, bg, fg, bold = channel.isHd)
    }
    if (channel.geoBlocked) {
        ChannelTagPill(
            "GEO",
            if (rowFocused) MatrixColors.GeoBgLight else MatrixColors.GeoBgDark,
            if (rowFocused) MatrixColors.GeoTextLight else MatrixColors.GeoTextDark,
        )
    }
    if (channel.isCleartextHttp) {
        ChannelTagPill(
            "HTTP",
            if (rowFocused) MatrixColors.HttpBgLight else MatrixColors.HttpBgDark,
            if (rowFocused) MatrixColors.HttpTextLight else MatrixColors.HttpTextDark,
        )
    }
}

@Composable
private fun ChannelTagPill(label: String, background: Color, foreground: Color, bold: Boolean = false) {
    Text(
        text = label,
        color = foreground,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(background)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** Pick among the built-in legal free-to-air sources or manage custom M3U playlists. */
@Composable
internal fun IptvSourcesScreen(
    repository: IptvRepository,
    back: () -> Unit,
    addCustom: () -> Unit,
    notice: (String) -> Unit,
) {
    var sources by remember { mutableStateOf(repository.allSources()) }
    var enabledIds by remember { mutableStateOf(repository.enabledSourceIds()) }
    var allowHttp by remember { mutableStateOf(repository.allowHttpStreams) }
    var epgEnabled by remember { mutableStateOf(repository.epgEnabled) }
    var selectedLanguage by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val langRowState = rememberLazyListState()
    val catRowState = rememberLazyListState()
    val filterFocus = remember { FocusRequester() }
    var inTopControls by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    fun jumpToFilters() {
        scope.launch {
            inTopControls = true
            if (langRowState.firstVisibleItemIndex > 0 || langRowState.firstVisibleItemScrollOffset > 0) {
                langRowState.scrollToItem(0)
                withFrameNanos { }
            }
            if (!runCatching { filterFocus.requestFocus() }.getOrDefault(false)) {
                withFrameNanos { }
                runCatching { filterFocus.requestFocus() }
            }
            listState.scrollToItem(0)
        }
    }

    BackHandler {
        val scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        if (scrolled || !inTopControls) jumpToFilters() else back()
    }

    val languages = remember(sources) { listOf("" to "All languages") + IptvPlaylist.sourceLanguages(sources).map { it to it } }
    val categories = remember(sources) { listOf("" to "All categories") + IptvPlaylist.sourceCategories(sources).map { it to it } }
    val filteredSources = remember(sources, selectedLanguage, selectedCategory) {
        IptvPlaylist.filterSources(sources, selectedLanguage, selectedCategory)
    }

    Column(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == KeyEvent.ACTION_DOWN &&
                    (native.keyCode == KeyEvent.KEYCODE_MENU || native.keyCode == KeyEvent.KEYCODE_SEARCH)
                ) {
                    jumpToFilters(); true
                } else false
            }
    ) {
        MatrixPageHeader("IPTV sources", back)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MatrixLayout.focusInset, vertical = 4.dp)
                .onFocusChanged { if (it.hasFocus) inTopControls = true },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Press OK to enable or disable any playlist. Hold OK on a custom source to remove it. Back/Menu jumps to filters.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MatrixButton(
                    onClick = {
                        val next = !allowHttp
                        allowHttp = next
                        repository.allowHttpStreams = next
                        notice(
                            if (next) "Unencrypted HTTP streams enabled. Turn off anytime in IPTV sources."
                            else "HTTP streams disabled (HTTPS only)."
                        )
                    },
                    compact = true,
                    role = if (allowHttp) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                ) { Text(if (allowHttp) "HTTP streams: ON" else "HTTP streams: OFF") }
                MatrixButton(
                    onClick = {
                        val next = !epgEnabled
                        epgEnabled = next
                        repository.epgEnabled = next
                        notice(if (next) "EPG guide enabled." else "EPG guide turned off.")
                    },
                    compact = true,
                    role = if (epgEnabled) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                ) { Text(if (epgEnabled) "EPG guide: ON" else "EPG guide: OFF") }
                Spacer(Modifier.weight(1f))
                MatrixButton(onClick = addCustom, compact = true, role = MatrixControlRole.Action) { Text("Add M3U URL") }
            }
        }
        LazyRow(
            state = langRowState,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .onFocusChanged { if (it.hasFocus) inTopControls = true }
                .matrixHorizontalScrollEdges({ langRowState.canScrollBackward }, { langRowState.canScrollForward }),
            contentPadding = PaddingValues(horizontal = MatrixLayout.focusInset),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(languages, key = { "lang:" + it.first }, contentType = { "lang-chip" }) { (key, label) ->
                MatrixButton(
                    onClick = { selectedLanguage = key; scope.launch { listState.scrollToItem(0) } },
                    modifier = if (key.isEmpty()) Modifier.focusRequester(filterFocus) else Modifier,
                    compact = true,
                    role = if (selectedLanguage == key) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                ) { Text(label) }
            }
        }
        LazyRow(
            state = catRowState,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 6.dp)
                .onFocusChanged { if (it.hasFocus) inTopControls = true }
                .matrixHorizontalScrollEdges({ catRowState.canScrollBackward }, { catRowState.canScrollForward }),
            contentPadding = PaddingValues(horizontal = MatrixLayout.focusInset),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(categories, key = { "cat:" + it.first }, contentType = { "cat-chip" }) { (key, label) ->
                MatrixButton(
                    onClick = { selectedCategory = key; scope.launch { listState.scrollToItem(0) } },
                    compact = true,
                    role = if (selectedCategory == key) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                ) { Text(label) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MatrixScrollViewport(Modifier.fillMaxSize()) {
                if (filteredSources.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("No playlists match this language and category filter.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                            MatrixButton(onClick = { selectedLanguage = ""; selectedCategory = "" }) { Text("Clear filters") }
                        }
                    }
                } else LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged { if (it.hasFocus) inTopControls = false }
                        .matrixScrollEdges({ listState.canScrollBackward }, { listState.canScrollForward }),
                    contentPadding = PaddingValues(MatrixLayout.focusInset),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filteredSources, key = { it.id }, contentType = { "source" }) { source ->
                        val enabled = source.id in enabledIds
                        MatrixButton(
                            role = if (enabled) MatrixControlRole.Commit else MatrixControlRole.Option,
                            menuRow = true,
                            onClick = {
                                val next = repository.toggleSourceEnabled(source.id)
                                enabledIds = repository.enabledSourceIds()
                                if (next) repository.activeSourceId = source.id
                                notice("${if (next) "Enabled" else "Disabled"} ${source.name}")
                            },
                            onLongClick = if (source.builtIn) null else {
                                {
                                    repository.removeCustomSource(source.id)
                                    sources = repository.allSources()
                                    enabledIds = repository.enabledSourceIds()
                                    notice("Removed ${source.name}")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(source.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${if (enabled) "ON" else "OFF"} · ${source.language} · ${source.category}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (enabled) LocalContentColor.current else LocalContentColor.current.copy(alpha = 0.72f),
                                    )
                                }
                                Text(
                                    source.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LocalContentColor.current.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Add a custom HTTP/HTTPS M3U or M3U8 playlist URL. */
@Composable
internal fun IptvAddSourceScreen(
    repository: IptvRepository,
    back: () -> Unit,
    notice: (String) -> Unit,
) {
    SettingsForm(
        title = "Add M3U playlist",
        help = "Enter a name and a public HTTP or HTTPS .m3u / .m3u8 playlist URL.",
        fields = listOf(
            FormField("name", "Playlist name", ""),
            FormField("url", "Playlist URL (https://...)", ""),
        ),
        back = back,
    ) { values ->
        val created = repository.addCustomSource(values["name"].orEmpty(), values["url"].orEmpty())
        if (created != null) {
            notice("Added ${created.name}")
            back()
        } else {
            notice("Enter a playlist name and a valid http:// or https:// URL.")
        }
    }
}
