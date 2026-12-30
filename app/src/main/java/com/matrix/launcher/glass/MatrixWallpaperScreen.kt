package com.matrix.launcher

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import androidx.core.content.edit
import kotlinx.coroutines.launch

@Composable
internal fun MatrixWallpaperScreen(page: String, repository: ComposeHomeRepository, windowWidth: androidx.compose.ui.unit.Dp, push: (String) -> Unit,
    back: () -> Unit, changed: () -> Unit, notice: (String) -> Unit) {
    val prefs = repository.prefs
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    fun save(block: android.content.SharedPreferences.Editor.() -> Unit) { prefs.edit { block() }; revision++; changed() }
    revision
    when (page) {
        "wallpapers" -> SettingsPage("Wallpapers", if (busy) "Working with your local collection…" else "Import your own pictures or download Commons landscapes. Up to 20 imports and 20 Commons images, stored at Full HD for offline rotation. Earlier saved pictures are kept.", listOf(
            SettingAction("Cinematic Home", if (prefs.getBoolean(CINEMATIC_HOME, false)) "On · Show artwork and details when browsing titles" else "Off · Keep the clock and wallpaper",
                checked = prefs.getBoolean(CINEMATIC_HOME, false)) {
                save { putBoolean(CINEMATIC_HOME, !prefs.getBoolean(CINEMATIC_HOME, false)) }
            },
            SettingAction("Import pictures", "Remote-friendly albums and pictures on this TV", MatrixControlRole.Action) { push("wallpaper-device") },
            SettingAction("Add from image URL", "Download any single HTTPS image for offline rotation", MatrixControlRole.Action) { push("wallpaper-add-url") },
            SettingAction("Add from RSS feed", prefs.getString(MatrixPrefs.WALLPAPER_RSS_URL, "").orEmpty().ifBlank { "Public XML RSS wallpaper feed (up to 5 images)" }) { push("wallpaper-rss") },
            SettingAction("4K API wallpapers", "Provider: ${CustomWallpapers.providerLabel(prefs.getString(MatrixPrefs.WALLPAPER_API_PROVIDER, CustomWallpapers.PROVIDER_WALLHAVEN).orEmpty())}") { push("wallpaper-api") },
            SettingAction("Choose saved wallpaper", "Browse imported pictures and saved Commons landscapes") { push("wallpaper-gallery") },
            SettingAction("Source · ${prefs.getString("wallpaper_mode", "both")}", "Use pictures or the focused artwork's ambient color", id = "wallpaper-source") { push("wallpaper-source") },
            SettingAction("Next wallpaper", role = MatrixControlRole.Action) { if (!busy) save { putLong("wallpaper_changed", 0) } },
            SettingAction(
                "Shuffle wallpapers",
                if (prefs.getBoolean(MatrixPrefs.WALLPAPER_SHUFFLE, true)) "On · Picks a random image on each rotation" else "Off · Cycles through saved images in order",
                checked = prefs.getBoolean(MatrixPrefs.WALLPAPER_SHUFFLE, true),
                id = "wallpaper-shuffle",
            ) { save { putBoolean(MatrixPrefs.WALLPAPER_SHUFFLE, !prefs.getBoolean(MatrixPrefs.WALLPAPER_SHUFFLE, true)) } },
            SettingAction("Rotate · ${prefs.getInt("rotation_minutes", 30)} minutes", id = "wallpaper-interval") { push("wallpaper-interval") },
            SettingAction("Daily Commons downloads", "Featured landscapes; no account or API key. Checks while the launcher is visible, at most once daily.", checked = prefs.getBoolean("commons_enabled", false)) { save { putBoolean("commons_enabled", !prefs.getBoolean("commons_enabled", false)) } },
            SettingAction("Download landscapes", prefs.getString("commons_status", null) ?: "Adds up to five pictures; retains saved images when offline", MatrixControlRole.Action) {
                if (!busy) scope.launch { busy = true; try { repository.wallpapers.refresh(true)?.let(notice); changed() } finally { busy = false } }
            },
            SettingAction("Wallpaper credits", "Creators, licenses and original Commons file pages") { push("wallpaper-credits") }
        ), back)
        "wallpaper-device" -> MatrixDevicePictures(page, repository, windowWidth, push, back, changed, notice)
        "wallpaper-add-url" -> SettingsForm(
            title = "Add wallpaper URL",
            help = "Paste any direct https:// JPG, PNG, or WebP image link. Saved locally for offline rotation.",
            fields = listOf(FormField("url", "Image URL (https://...)", "")),
            back = back,
        ) { values ->
            val url = values["url"].orEmpty().trim()
            if (!busy && url.isNotBlank()) {
                scope.launch {
                    busy = true
                    try {
                        notice(repository.wallpapers.importImageUrl(url))
                        changed()
                        back()
                    } finally { busy = false }
                }
            } else {
                notice("Enter a valid https:// image URL.")
            }
        }
        "wallpaper-rss" -> SettingsForm(
            title = "RSS wallpaper feed",
            help = "Paste a public XML RSS feed URL (saves up to 5 images locally for offline rotation).",
            fields = listOf(FormField("url", "RSS feed URL (https://...)", prefs.getString(MatrixPrefs.WALLPAPER_RSS_URL, "").orEmpty())),
            back = back,
        ) { values ->
            val url = values["url"].orEmpty().trim()
            if (!busy && url.isNotBlank()) {
                save { putString(MatrixPrefs.WALLPAPER_RSS_URL, url) }
                scope.launch {
                    busy = true
                    try {
                        notice(repository.wallpapers.importRssFeed(url))
                        changed()
                        back()
                    } finally { busy = false }
                }
            } else {
                notice("Enter a valid https:// RSS feed URL.")
            }
        }
        "wallpaper-api" -> {
            val provider = prefs.getString(MatrixPrefs.WALLPAPER_API_PROVIDER, CustomWallpapers.PROVIDER_WALLHAVEN).orEmpty()
            val savedKey = prefs.getString(MatrixPrefs.WALLPAPER_API_KEY, "").orEmpty()
            val savedQuery = prefs.getString(MatrixPrefs.WALLPAPER_API_QUERY, "4k landscape").orEmpty()
            val customStatus = prefs.getString(MatrixPrefs.WALLPAPER_CUSTOM_STATUS, "").orEmpty()
            SettingsPage(
                "4K API wallpapers",
                customStatus.ifBlank { "Uses official APIs (Wallhaven works without a key; Unsplash & Pexels need your own free key)." },
                listOf(
                    SettingAction("Provider · ${CustomWallpapers.providerLabel(provider)}", "Switch between Wallhaven, Unsplash, and Pexels") { push("wallpaper-api-provider") },
                    SettingAction("API key & search", "Query: $savedQuery · ${if (savedKey.isBlank()) "No key set" else "Key saved"}") { push("wallpaper-api-form") },
                    SettingAction(
                        if (busy) "Downloading…" else "Download 4K wallpapers",
                        "Saves up to 5 16:9 images offline",
                        role = MatrixControlRole.Commit,
                    ) {
                        if (!busy) scope.launch {
                            busy = true
                            try {
                                notice(repository.wallpapers.downloadFromApi(provider, savedKey, savedQuery))
                                changed()
                            } finally { busy = false }
                        }
                    },
                ),
                back,
            )
        }
        "wallpaper-api-provider" -> {
            val active = prefs.getString(MatrixPrefs.WALLPAPER_API_PROVIDER, CustomWallpapers.PROVIDER_WALLHAVEN).orEmpty()
            SettingsPage(
                "Wallpaper API provider",
                "Select an official licensed source for 16:9 wallpapers.",
                listOf(
                    CustomWallpapers.PROVIDER_WALLHAVEN to "Wallhaven (no key needed for SFW)",
                    CustomWallpapers.PROVIDER_UNSPLASH to "Unsplash (requires free Access Key)",
                    CustomWallpapers.PROVIDER_PEXELS to "Pexels (requires free API Key)",
                ).map { (id, desc) ->
                    SettingAction(CustomWallpapers.providerLabel(id), desc, selected = active == id, id = id) {
                        save { putString(MatrixPrefs.WALLPAPER_API_PROVIDER, id) }
                        back()
                    }
                },
                back,
            )
        }
        "wallpaper-api-form" -> SettingsForm(
            title = "API key & search",
            help = "Optional for Wallhaven SFW; required for Unsplash or Pexels. Keys stay local on this TV.",
            fields = listOf(
                FormField("query", "Search topic", prefs.getString(MatrixPrefs.WALLPAPER_API_QUERY, "4k landscape").orEmpty()),
                FormField("key", "API key (optional for Wallhaven)", prefs.getString(MatrixPrefs.WALLPAPER_API_KEY, "").orEmpty()),
            ),
            back = back,
        ) { values ->
            save {
                putString(MatrixPrefs.WALLPAPER_API_QUERY, values["query"].orEmpty().trim().ifBlank { "4k landscape" })
                putString(MatrixPrefs.WALLPAPER_API_KEY, values["key"].orEmpty().trim())
            }
            notice("Saved API settings.")
            back()
        }
        "wallpaper-gallery" -> MatrixSavedWallpapers(repository, windowWidth, back, changed, notice)
        "wallpaper-source" -> SettingsPage("Wallpaper source", "With no pictures, Home uses the focused app or poster color.",
            listOf("both" to "All saved pictures", "local" to "Imported and earlier saved pictures", "downloaded" to "Commons downloads only", "off" to "Focused artwork color").map { (id, name) ->
                SettingAction(name, selected = prefs.getString("wallpaper_mode", "both") == id, id = id) { save { putString("wallpaper_mode", id); putLong("wallpaper_changed", 0) }; back() }
            }, back)
        "wallpaper-interval" -> SettingsPage("Rotation interval", "No background polling service.", listOf(15, 30, 60, 120).map { minutes ->
            SettingAction("$minutes minutes", selected = prefs.getInt("rotation_minutes", 30) == minutes) { save { putInt("rotation_minutes", minutes) }; back() }
        }, back)
        "wallpaper-credits" -> {
            val credits by produceState<List<WallpaperCredit>?>(null) { value = repository.wallpapers.credits() }
            if (credits.isNullOrEmpty()) MatrixStatusPage("Wallpaper credits",
                if (credits == null) "Loading credits…" else "No Commons downloads yet. Download landscapes to see their credits here.", credits == null, back)
            else SettingsPage("Wallpaper credits", "Downloaded images are resized and JPEG-encoded. Source links and original licenses are retained with each image.",
                credits.orEmpty().map { credit -> SettingAction(credit.title, "${credit.artist} · ${credit.license} · Resized", id = credit.id) { push("wallpaper-credit:${credit.id}") } }, back)
        }
        // Old restored navigation entries must not revive removed credential forms.
        else -> if (page.startsWith("wallpaper-credit:")) {
            val creditState by produceState<Pair<Boolean, WallpaperCredit?>>(false to null, page) {
                value = false to null
                val found = repository.wallpapers.credits().firstOrNull { it.id == page.substringAfter(':') }
                value = true to found
            }
            val (loaded, credit) = creditState
            when {
                !loaded -> MatrixStatusPage("Wallpaper credit", "Loading credit…", true, back)
                credit != null -> MatrixQrPage("Wallpaper credit", credit.page,
                    "${credit.title}\n${credit.artist} · ${credit.license}\nResized and JPEG-encoded. Scan for original file, full attribution and license.", back)
                else -> MatrixStatusPage("Wallpaper credit", "This picture is no longer in the cache.", false, back)
            }
        } else if (page.startsWith("wallpaper-device:")) MatrixDevicePictures(page, repository, windowWidth, push, back, changed, notice)
        else SettingsPage("Wallpapers", "Reddit integration has been removed. Saved pictures are kept offline.",
                listOf(SettingAction("Wallpaper settings", role = MatrixControlRole.Action) { back() }), back)
    }
}

@Composable
private fun MatrixSavedWallpapers(repository: ComposeHomeRepository, windowWidth: androidx.compose.ui.unit.Dp, back: () -> Unit, changed: () -> Unit, notice: (String) -> Unit) {
    val files by produceState<List<java.io.File>?>(null, repository) { value = repository.wallpapers.collection() }
    val scope = rememberCoroutineScope()
    val initial = remember { androidx.compose.ui.focus.FocusRequester() }
    val grid = rememberLazyGridState()
    val current = repository.prefs.getString("wallpaper_current", "")
    val cards = remember(files, current) { files.orEmpty().mapIndexed { index, file -> MediaCard(file.absolutePath, "Picture ${index + 1}", file.toURI().toString(), file.absolutePath,
        "matrix.wallpaper", false, 0, 0, if (file.absolutePath == current) "Current wallpaper" else "") } }
    val currentIndex = remember(cards, current) { cards.restoreCardIndex(current) }
    androidx.compose.foundation.layout.Column {
        MatrixPageHeader("Saved wallpapers", back, if (cards.isEmpty()) initial else null)
        when {
            files == null -> MatrixLoadState("Loading saved pictures…", true)
            cards.isEmpty() -> MatrixLoadState("No saved pictures. Import an image or download Commons landscapes first.")
            else -> MatrixMediaGrid(cards, windowWidth, 3, grid,
                cards[currentIndex].id,
                initial, { _, _ -> }, { card -> scope.launch {
                    if (repository.wallpapers.select(card.link)) { changed(); back() }
                    else notice("This picture is no longer available.")
                } }, modifier = androidx.compose.ui.Modifier.weight(1f))
        }
    }
    LaunchedEffect(cards, currentIndex) {
        if (cards.isNotEmpty()) grid.revealCard(currentIndex, cards[currentIndex].id)
        withFrameNanos { }
        initial.requestFocus()
    }
}
