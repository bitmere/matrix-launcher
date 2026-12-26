@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.matrix.launcher

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.matrix.launcher.core.IptvPlaylist
import kotlinx.coroutines.launch

/** Full-screen D-pad browser for free-to-air and custom M3U Live TV channels. */
@Composable
internal fun IptvScreen(
    repository: IptvRepository,
    back: () -> Unit,
    openSources: () -> Unit,
    notice: (String) -> Unit,
    onPlay: (List<IptvPlaylist.Channel>, Int, Map<String, String>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val chipState = rememberLazyListState()
    val sourceChipState = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }

    val enabledSources = remember { mutableStateListOf<IptvPlaylist.Source>().apply { addAll(repository.enabledSources()) } }
    val sourceNames = remember(enabledSources.size) {
        repository.allSources().associate { it.id to it.name }
    }
    var activeSourceId by remember { mutableStateOf(repository.activeSourceId) }
    val isAllEnabledSelected = activeSourceId == IptvPlaylist.ALL_ENABLED_SOURCE_ID && enabledSources.size > 1
    val activeSource = if (isAllEnabledSelected) null else {
        enabledSources.firstOrNull { it.id == activeSourceId } ?: enabledSources.firstOrNull()
    }

    var loadResult by remember { mutableStateOf<IptvLoadResult?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf("") }
    var favoriteUrls by remember { mutableStateOf(repository.favorites()) }
    var sortMode by remember { mutableStateOf(repository.sortMode) }
    var hideUnplayable by remember { mutableStateOf(repository.hideUnplayable) }
    var inTopControls by remember { mutableStateOf(true) }

    val gridScrolled by remember {
        derivedStateOf { gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0 }
    }

    fun jumpToFilters() {
        scope.launch {
            gridState.scrollToItem(0)
            withFrameNanos { }
            runCatching { searchFocus.requestFocus() }
        }
    }

    BackHandler {
        if (gridScrolled || !inTopControls) {
            jumpToFilters()
        } else {
            back()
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
    val groups = remember(allChannels) { IptvPlaylist.groups(allChannels) }
    val hdCount = remember(allChannels) { allChannels.count { it.isHd } }
    val unplayableCount = remember(allChannels) { allChannels.count { it.geoBlocked || it.isCleartextHttp } }
    val filtered = remember(allChannels, query, selectedGroup, favoriteUrls, sortMode, hideUnplayable) {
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

    Column(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (native.keyCode) {
                    KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SEARCH -> {
                        jumpToFilters()
                        true
                    }
                    else -> false
                }
            }
    ) {
        MatrixPageHeader("Live TV", back)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MatrixLayout.focusInset, vertical = 4.dp)
                .onFocusChanged { if (it.hasFocus) inTopControls = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MatrixTextEntry(
                label = "Search channels",
                value = query,
                changed = { query = it },
                focus = searchFocus,
                modifier = Modifier.weight(1f),
                compact = true,
                showLabel = false,
                placeholder = when {
                    isAllEnabledSelected -> "Search all ${enabledSources.size} enabled sources…"
                    activeSource != null -> "Search ${activeSource.name}…"
                    else -> "Search channels…"
                },
                next = { scope.launch { gridState.animateScrollToItem(0) } },
            )
            MatrixButton(
                onClick = {
                    val next = sortMode.next()
                    sortMode = next
                    repository.sortMode = next
                    scope.launch { gridState.scrollToItem(0) }
                },
                role = if (sortMode == IptvPlaylist.SortMode.CLARITY) MatrixControlRole.Commit else MatrixControlRole.Action,
            ) { Text("Sort: ${sortMode.label}") }
            MatrixButton(
                onClick = { if (!loading && enabledSources.isNotEmpty()) refreshToken++ },
            ) { Text(if (loading) "Loading…" else "Refresh") }
            MatrixButton(
                onClick = openSources,
                role = MatrixControlRole.Action,
            ) { Text("Sources (${enabledSources.size}/${repository.allSources().size})") }
        }

        if (enabledSources.size > 1) {
            LazyRow(
                state = sourceChipState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp)
                    .onFocusChanged { if (it.hasFocus) inTopControls = true }
                    .matrixHorizontalScrollEdges({ sourceChipState.canScrollBackward }, { sourceChipState.canScrollForward }),
                contentPadding = PaddingValues(horizontal = MatrixLayout.focusInset),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = IptvPlaylist.ALL_ENABLED_SOURCE_ID) {
                    MatrixButton(
                        onClick = {
                            repository.activeSourceId = IptvPlaylist.ALL_ENABLED_SOURCE_ID
                            activeSourceId = IptvPlaylist.ALL_ENABLED_SOURCE_ID
                            scope.launch { gridState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (isAllEnabledSelected) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                    ) { Text("All enabled (${enabledSources.size})") }
                }
                items(enabledSources, key = { it.id }) { source ->
                    MatrixButton(
                        onClick = {
                            repository.activeSourceId = source.id
                            activeSourceId = source.id
                            scope.launch { gridState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (!isAllEnabledSelected && activeSource?.id == source.id) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                    ) { Text(source.name) }
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MatrixLayout.focusInset, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                when {
                    enabledSources.isEmpty() -> "No IPTV sources enabled. Open Sources to turn on Telugu, Movies, or other playlists."
                    loadResult != null -> {
                        val header = if (isAllEnabledSelected) "All enabled" else activeSource?.name.orEmpty()
                        val shown = if (filtered.size != allChannels.size) "Showing ${filtered.size} of ${allChannels.size}" else loadResult!!.status
                        "$header · $shown"
                    }
                    else -> "Loading ${if (isAllEnabledSelected) "${enabledSources.size} sources" else activeSource?.name.orEmpty()}…"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (allChannels.isNotEmpty()) {
                Text(
                    "Hold OK to favorite · Back/Menu for filters",
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }

        if (allChannels.isNotEmpty()) {
            val chips = remember(groups, favoriteUrls.size, hdCount) {
                buildList {
                    add("" to "All")
                    if (hdCount > 0) add(IptvPlaylist.HD_GROUP_FILTER to "HD / 1080p+ ($hdCount)")
                    if (favoriteUrls.isNotEmpty()) add(IptvPlaylist.FAVORITES_GROUP_FILTER to "Favorites")
                    groups.forEach { add(it to it) }
                }
            }
            LazyRow(
                state = chipState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .onFocusChanged { if (it.hasFocus) inTopControls = true }
                    .matrixHorizontalScrollEdges({ chipState.canScrollBackward }, { chipState.canScrollForward }),
                contentPadding = PaddingValues(horizontal = MatrixLayout.focusInset),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (unplayableCount > 0) {
                    item(key = "__hide_unplayable__") {
                        MatrixButton(
                            onClick = {
                                hideUnplayable = !hideUnplayable
                                repository.hideUnplayable = hideUnplayable
                                scope.launch { gridState.scrollToItem(0) }
                            },
                            compact = true,
                            role = if (hideUnplayable) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                        ) { Text(if (hideUnplayable) "HTTPS only" else "Hide HTTP/Geo ($unplayableCount)") }
                    }
                }
                items(chips, key = { it.first }) { (groupKey, label) ->
                    MatrixButton(
                        onClick = {
                            selectedGroup = groupKey
                            scope.launch { gridState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (selectedGroup == groupKey) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                    ) { Text(label) }
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            MatrixScrollViewport(Modifier.fillMaxSize()) {
                when {
                    loading && allChannels.isEmpty() && enabledSources.isNotEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "Loading free channels from ${if (isAllEnabledSelected) "${enabledSources.size} enabled sources" else activeSource?.name.orEmpty()}…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    filtered.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    if (allChannels.isEmpty()) "No channels loaded from this source."
                                    else "No channels match your filter.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (query.isNotBlank() || selectedGroup.isNotBlank() || hideUnplayable) {
                                        MatrixButton(onClick = {
                                            query = ""
                                            selectedGroup = ""
                                            hideUnplayable = false
                                            repository.hideUnplayable = false
                                        }) { Text("Clear filters") }
                                    }
                                    MatrixButton(onClick = openSources, role = MatrixControlRole.Action) { Text("Choose source") }
                                }
                            }
                        }
                    }
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            state = gridState,
                            modifier = Modifier
                                .fillMaxSize()
                                .onFocusChanged { if (it.hasFocus) inTopControls = false }
                                .matrixScrollEdges({ gridState.canScrollBackward }, { gridState.canScrollForward }),
                            contentPadding = PaddingValues(
                                start = MatrixLayout.focusInset,
                                end = MatrixLayout.focusInset,
                                top = 4.dp,
                                bottom = 48.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(filtered, key = { _, ch -> ch.id }) { index, channel ->
                                val isFav = channel.streamUrl in favoriteUrls
                                val sourceLabel = sourceNames[channel.sourceId]
                                val metaLine = if (isAllEnabledSelected && !sourceLabel.isNullOrBlank()) {
                                    "${channel.group} · $sourceLabel"
                                } else {
                                    channel.group
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(MatrixCardDefaults.artworkShape)
                                        .background(Color.White.copy(alpha = 0.045f))
                                ) {
                                    MatrixButton(
                                        onClick = { onPlay(filtered, index, sourceNames) },
                                        onLongClick = {
                                            val added = repository.toggleFavorite(channel)
                                            favoriteUrls = repository.favorites()
                                            notice(
                                                if (added) "Added ${channel.displayName} to Live TV favorites"
                                                else "Removed ${channel.displayName} from Live TV favorites"
                                            )
                                        },
                                        menuRow = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Text(
                                                if (channel.channelNumber.isNotBlank()) "#${channel.channelNumber}" else "${index + 1}",
                                                Modifier.widthIn(min = 38.dp),
                                                color = LocalContentColor.current.copy(alpha = 0.62f),
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                            )
                                            Box(
                                                Modifier
                                                    .size(54.dp, 36.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(Color.White.copy(alpha = 0.09f)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                var logoLoaded by remember(channel.logoUrl) { mutableStateOf(false) }
                                                if (!logoLoaded) {
                                                    Text(
                                                        channel.displayName.filter { it.isLetterOrDigit() }.take(2).uppercase().ifEmpty { "TV" },
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        color = LocalContentColor.current.copy(alpha = 0.72f),
                                                    )
                                                }
                                                if (channel.logoUrl.isNotBlank()) {
                                                    AsyncImage(
                                                        model = channel.logoUrl,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Fit,
                                                        onSuccess = { logoLoaded = true },
                                                        modifier = Modifier.fillMaxSize().padding(3.dp),
                                                    )
                                                }
                                            }
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(
                                                    channel.displayName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    if (channel.qualityLabel.isNotBlank()) {
                                                        val badgeBg = if (channel.isHd) {
                                                            Color(0xFF4CC9F0).copy(alpha = 0.22f)
                                                        } else {
                                                            Color.White.copy(alpha = 0.12f)
                                                        }
                                                        val badgeFg = if (channel.isHd) {
                                                            Color(0xFF9BE7FF)
                                                        } else {
                                                            LocalContentColor.current.copy(alpha = 0.78f)
                                                        }
                                                        ChannelTagPill(channel.qualityLabel, badgeBg, badgeFg, bold = channel.isHd)
                                                    }
                                                    if (channel.geoBlocked) {
                                                        ChannelTagPill("GEO", Color(0xFFFF9F1C).copy(alpha = 0.22f), Color(0xFFFFCA7A))
                                                    }
                                                    if (channel.isCleartextHttp) {
                                                        ChannelTagPill("HTTP", Color(0xFFFF6B6B).copy(alpha = 0.20f), Color(0xFFFFB4B4))
                                                    }
                                                    Text(
                                                        metaLine,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = LocalContentColor.current.copy(alpha = 0.72f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            if (isFav) {
                                                Text(
                                                    "★",
                                                    color = MaterialTheme.colorScheme.primary,
                                                    style = MaterialTheme.typography.titleMedium,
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

            androidx.compose.animation.AnimatedVisibility(
                visible = gridScrolled && filtered.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = MatrixLayout.focusInset, bottom = 10.dp),
            ) {
                MatrixButton(
                    onClick = ::jumpToFilters,
                    compact = true,
                    role = MatrixControlRole.Action,
                ) { Text("↑ Filters") }
            }
        }
    }
}

@Composable
private fun ChannelTagPill(
    label: String,
    background: Color,
    foreground: Color,
    bold: Boolean = false,
) {
    Text(
        text = label,
        color = foreground,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 1.dp),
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
    var selectedLanguage by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val langRowState = rememberLazyListState()
    val catRowState = rememberLazyListState()
    val filterFocus = remember { FocusRequester() }
    var inTopControls by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    val listScrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }

    fun jumpToFilters() {
        scope.launch {
            listState.scrollToItem(0)
            withFrameNanos { }
            runCatching { filterFocus.requestFocus() }
        }
    }

    BackHandler {
        if (listScrolled || !inTopControls) {
            jumpToFilters()
        } else {
            back()
        }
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
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MatrixLayout.focusInset, vertical = 6.dp)
                .onFocusChanged { if (it.hasFocus) inTopControls = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Press OK to enable or disable any playlist. Hold OK on a custom source to remove it. Back/Menu jumps to filters.",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MatrixButton(onClick = addCustom, role = MatrixControlRole.Action) { Text("Add M3U URL") }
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
            items(languages, key = { "lang:" + it.first }) { (key, label) ->
                MatrixButton(
                    onClick = {
                        selectedLanguage = key
                        scope.launch { listState.scrollToItem(0) }
                    },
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
            items(categories, key = { "cat:" + it.first }) { (key, label) ->
                MatrixButton(
                    onClick = {
                        selectedCategory = key
                        scope.launch { listState.scrollToItem(0) }
                    },
                    compact = true,
                    role = if (selectedCategory == key) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                ) { Text(label) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MatrixScrollViewport(Modifier.fillMaxSize()) {
                if (filteredSources.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                "No playlists match this language and category filter.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyLarge,
                            )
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
                    items(filteredSources, key = { it.id }) { source ->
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
            androidx.compose.animation.AnimatedVisibility(
                visible = listScrolled && filteredSources.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = MatrixLayout.focusInset, bottom = 10.dp),
            ) {
                MatrixButton(
                    onClick = ::jumpToFilters,
                    compact = true,
                    role = MatrixControlRole.Action,
                ) { Text("↑ Filters") }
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
