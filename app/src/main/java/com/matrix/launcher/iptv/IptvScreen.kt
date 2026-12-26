@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.matrix.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    onPlay: (List<IptvPlaylist.Channel>, Int, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val chipState = rememberLazyListState()
    val sourceChipState = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }

    val enabledSources = remember { mutableStateListOf<IptvPlaylist.Source>().apply { addAll(repository.enabledSources()) } }
    var activeSourceId by remember { mutableStateOf(repository.activeSourceId) }
    val activeSource = enabledSources.firstOrNull { it.id == activeSourceId } ?: enabledSources.firstOrNull()
    var loadResult by remember { mutableStateOf<IptvLoadResult?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf("") }
    var favoriteUrls by remember { mutableStateOf(repository.favorites()) }

    LaunchedEffect(activeSource?.id, refreshToken) {
        if (activeSource == null) {
            loadResult = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        selectedGroup = ""
        loadResult = repository.loadChannels(activeSource, forceRefresh = refreshToken > 0)
        loading = false
    }

    val allChannels = loadResult?.channels.orEmpty()
    val groups = remember(allChannels) { IptvPlaylist.groups(allChannels) }
    val filtered = remember(allChannels, query, selectedGroup, favoriteUrls) {
        IptvPlaylist.filter(allChannels, query, selectedGroup, favoriteUrls)
    }

    Column(Modifier.fillMaxSize()) {
        MatrixPageHeader("Live TV", back)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MatrixLayout.focusInset, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MatrixTextEntry(
                label = "Search channels",
                value = query,
                changed = { query = it },
                focus = searchFocus,
                modifier = Modifier.weight(1f),
                compact = true,
                showLabel = false,
                placeholder = if (activeSource != null) "Search ${activeSource.name}…" else "Search channels…",
                next = { scope.launch { listState.animateScrollToItem(0) } },
            )
            MatrixButton(
                onClick = { if (!loading && activeSource != null) refreshToken++ },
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
                    .padding(top = 6.dp, bottom = 2.dp)
                    .matrixHorizontalScrollEdges({ sourceChipState.canScrollBackward }, { sourceChipState.canScrollForward }),
                contentPadding = PaddingValues(horizontal = MatrixLayout.focusInset),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(enabledSources, key = { it.id }) { source ->
                    MatrixButton(
                        onClick = {
                            repository.activeSourceId = source.id
                            activeSourceId = source.id
                            scope.launch { listState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (activeSource?.id == source.id) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                    ) { Text(source.name) }
                }
            }
        }

        Text(
            when {
                activeSource == null -> "No IPTV sources enabled. Open Sources to turn on Telugu, Movies, or other playlists."
                loadResult != null -> "${activeSource.name} · ${loadResult!!.status}"
                else -> "Loading ${activeSource.name}…"
            },
            Modifier.padding(horizontal = MatrixLayout.focusInset, vertical = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (allChannels.isNotEmpty()) {
            val chips = remember(groups, favoriteUrls.size) {
                buildList {
                    add("" to "All")
                    if (favoriteUrls.isNotEmpty()) add("__favorites__" to "Favorites")
                    groups.forEach { add(it to it) }
                }
            }
            LazyRow(
                state = chipState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .matrixHorizontalScrollEdges({ chipState.canScrollBackward }, { chipState.canScrollForward }),
                contentPadding = PaddingValues(horizontal = MatrixLayout.focusInset),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(chips, key = { it.first }) { (groupKey, label) ->
                    MatrixButton(
                        onClick = {
                            selectedGroup = groupKey
                            scope.launch { listState.scrollToItem(0) }
                        },
                        compact = true,
                        role = if (selectedGroup == groupKey) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                    ) { Text(label) }
                }
            }
        }

        MatrixScrollViewport(Modifier.weight(1f)) {
            when {
                loading && allChannels.isEmpty() && activeSource != null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Loading free channels from ${activeSource.name}…",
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
                                if (query.isNotBlank() || selectedGroup.isNotBlank()) {
                                    MatrixButton(onClick = { query = ""; selectedGroup = "" }) { Text("Clear filter") }
                                }
                                MatrixButton(onClick = openSources, role = MatrixControlRole.Action) { Text("Choose source") }
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .matrixScrollEdges({ listState.canScrollBackward }, { listState.canScrollForward }),
                        contentPadding = PaddingValues(
                            start = MatrixLayout.focusInset,
                            end = MatrixLayout.focusInset,
                            top = 6.dp,
                            bottom = 24.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(filtered, key = { _, ch -> ch.id }) { index, channel ->
                            val isFav = channel.streamUrl in favoriteUrls
                            MatrixButton(
                                onClick = { onPlay(filtered, index, activeSource?.name.orEmpty()) },
                                onLongClick = {
                                    val added = repository.toggleFavorite(channel)
                                    favoriteUrls = repository.favorites()
                                    notice(
                                        if (added) "Added ${channel.name} to Live TV favorites"
                                        else "Removed ${channel.name} from Live TV favorites"
                                    )
                                },
                                menuRow = true,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    Text(
                                        "${index + 1}",
                                        Modifier.width(44.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    Box(
                                        Modifier
                                            .size(56.dp, 36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White.copy(alpha = 0.08f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        var logoLoaded by remember(channel.logoUrl) { mutableStateOf(false) }
                                        if (!logoLoaded) {
                                            Text(
                                                channel.name.filter { it.isLetterOrDigit() }.take(2).uppercase().ifEmpty { "TV" },
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            channel.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "${channel.group} · Hold OK to ${if (isFav) "unfavorite" else "favorite"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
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
}

/** Pick among the 12 built-in legal free-to-air sources or manage custom M3U playlists. */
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
    val scope = rememberCoroutineScope()

    val languages = remember(sources) { listOf("" to "All languages") + IptvPlaylist.sourceLanguages(sources).map { it to it } }
    val categories = remember(sources) { listOf("" to "All categories") + IptvPlaylist.sourceCategories(sources).map { it to it } }
    val filteredSources = remember(sources, selectedLanguage, selectedCategory) {
        IptvPlaylist.filterSources(sources, selectedLanguage, selectedCategory)
    }

    Column(Modifier.fillMaxSize()) {
        MatrixPageHeader("IPTV sources", back)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MatrixLayout.focusInset, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Press OK to enable or disable any playlist. Hold OK on a custom source to remove it.",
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
        MatrixScrollViewport(Modifier.weight(1f)) {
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
                                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                source.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
