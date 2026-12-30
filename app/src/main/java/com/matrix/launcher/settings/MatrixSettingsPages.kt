package com.matrix.launcher

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.AccessDeniedException

/**
 * Data-driven home settings pages (P1/N4).
 *
 * The page ids, titles, descriptions, defaults and writes here are exactly
 * the ones that used to be inline in MatrixHomeApp's `when (page)` in
 * MatrixHomeScreen.kt; only the location changed. MatrixHomeApp dispatches
 * these ids through [matrixHomeSettingsPage] / [MatrixSettingsPage] and keeps
 * every other branch inline.
 *
 * Pages in this registry: "settings", "appearance", "idle-clock", "channels",
 * "limits", "size", "about", "theme", "backup".
 *
 * Pages deliberately left inline in MatrixHomeScreen.kt:
 * - "aot-control": owns LaunchedEffect state (DEX status / compiling) and its
 *   status rows; forcing it into this registry would hide that state.
 * - "data-credits" / "licenses": delegate to other screens (MatrixDataCredits
 *   / MatrixLicenseScreen), not SettingsPage/MatrixMenu definitions.
 * - "apps" / "favorites" / "sources" / "app-options" / "order" / "list" /
 *   "inputs" / "search" / "integrations" / "simkl…" / "wallpaper…" /
 *   "home-…": not home settings pages.
 *
 * Titles/descriptions come from string resources. [SettingsPageDef.descriptionRes]
 * is 0 when a page has no static description: "settings" has none, and
 * "channels" / "about" compute theirs in [SettingsPageDef.build] (listings
 * permission / app version). Dynamic row text (idle-clock minutes, per-app
 * card counts) is likewise built in [SettingsPageDef.build], which is a
 * @Composable lambda so it can call stringResource.
 */
internal class MatrixSettingsPageScope(
    val repository: ComposeHomeRepository,
    val snapshot: HomeSnapshot,
    val loading: Boolean,
    val reloadStatus: String,
    val listingsAllowed: Boolean,
    val allowListings: () -> Unit,
    val push: (String) -> Unit,
    val back: () -> Unit,
    val refresh: (Boolean) -> Unit,
    val open: (Intent) -> Unit,
    val openOrderPage: (OrderPage) -> Unit,
    val context: Context,
    /**
     * Everything below has a default, so the scope can be built by
     * MatrixHomeScreen.kt without passing them: notices toast on the settings
     * context, recreate restarts the hosting activity, and the SAF calls
     * delegate to the launchers ComposeHomeActivity registers in onCreate
     * (see MatrixSaf). A caller may still pass explicit callbacks.
     */
    val notice: (String) -> Unit = { message ->
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
    },
    val recreate: () -> Unit = { (context as? android.app.Activity)?.recreate() },
    val openDocument: (mimeTypes: Array<String>, onResult: (android.net.Uri?) -> Unit) -> Unit =
        { mimeTypes, onResult -> MatrixSaf.notice(context, MatrixSaf.open(mimeTypes, onResult), notice) },
    val createDocument: (fileName: String, mimeType: String, onResult: (android.net.Uri?) -> Unit) -> Unit =
        { fileName, mimeType, onResult -> MatrixSaf.notice(context, MatrixSaf.create(fileName, mimeType, onResult), notice) }
)

/** What a registry page renders: a [SettingsPage] action list or a [MatrixMenu]. */
internal sealed interface SettingsPageContent {
    /** Null means "use the def's [SettingsPageDef.descriptionRes]" (or "" when 0). */
    val description: String?

    data class Actions(
        val actions: List<SettingAction>,
        override val description: String? = null
    ) : SettingsPageContent

    data class Reader(val title: String, val text: String, val back: () -> Unit) : SettingsPageContent {
        override val description: String? = null
    }

    data class Menu(
        val entries: List<MatrixMenuItem>,
        override val description: String? = null,
        val onSelect: (Int) -> Unit
    ) : SettingsPageContent
}

internal data class SettingsPageDef(
    val id: String,
    val titleRes: Int,
    /** Static description resource, or 0 when there is none / it is dynamic (see [SettingsPageContent.description]). */
    val descriptionRes: Int,
    val build: @Composable (MatrixSettingsPageScope) -> SettingsPageContent
)

internal val matrixHomeSettingsPages: List<SettingsPageDef> = listOf(
    SettingsPageDef("settings", R.string.settings_home_title, 0) { scope ->
        val safeMode = scope.repository.safeMode
        SettingsPageContent.Actions(buildList {
            add(SettingAction(stringResource(R.string.settings_home_edit_favorites_title), stringResource(R.string.settings_home_edit_favorites_detail)) { scope.push("favorites") })
            add(SettingAction("Live TV & IPTV", "Watch free-to-air channels and manage M3U playlists") { scope.push("iptv") })
            add(SettingAction(stringResource(R.string.settings_home_channels_title), stringResource(R.string.settings_home_channels_detail)) { scope.push("channels") })
            add(SettingAction(stringResource(R.string.settings_home_appearance_title), stringResource(R.string.settings_home_appearance_detail)) { scope.push("appearance") })
            add(SettingAction(if (scope.loading) stringResource(R.string.settings_home_reloading_title) else stringResource(R.string.settings_home_reload_title),
                scope.reloadStatus.ifBlank { stringResource(R.string.settings_home_reload_detail) }, id = "reload") { if (!scope.loading) scope.refresh(true) })
            add(SettingAction(stringResource(R.string.settings_home_wallpapers_title), stringResource(R.string.settings_home_wallpapers_detail)) { scope.push("wallpapers") })
            add(SettingAction(stringResource(R.string.settings_home_integrations_title), stringResource(R.string.settings_home_integrations_detail)) { scope.push("integrations") })
            add(SettingAction(stringResource(R.string.settings_home_remote_title), stringResource(R.string.settings_home_remote_detail)) { scope.push("home-control") })
            add(SettingAction(stringResource(R.string.settings_home_aot_title), stringResource(R.string.settings_home_aot_detail)) { scope.push("aot-control") })
            if (safeMode) {
                add(SettingAction(stringResource(R.string.settings_safe_mode_active_title),
                    stringResource(R.string.settings_safe_mode_active_detail), isStatus = true))
                add(SettingAction(stringResource(R.string.settings_safe_mode_exit_title),
                    stringResource(R.string.settings_safe_mode_exit_detail), role = MatrixControlRole.Action) {
                    MatrixSafeMode.setEnabled(scope.repository.prefs, false)
                    scope.notice(scope.context.getString(R.string.settings_safe_mode_off))
                    scope.recreate()
                })
            }
            add(SettingAction(stringResource(R.string.settings_safe_mode_title),
                stringResource(R.string.settings_safe_mode_detail), checked = safeMode) {
                val next = !scope.repository.safeMode
                MatrixSafeMode.setEnabled(scope.repository.prefs, next)
                scope.notice(scope.context.getString(if (next) R.string.settings_safe_mode_on else R.string.settings_safe_mode_off))
                scope.recreate()
            })
            add(SettingAction(stringResource(R.string.settings_backup_title), stringResource(R.string.settings_backup_detail)) { scope.push("backup") })
            add(SettingAction(stringResource(R.string.settings_home_about_title), stringResource(R.string.settings_home_about_detail)) { scope.push("about") })
            add(SettingAction(stringResource(R.string.settings_home_tv_settings_title), stringResource(R.string.settings_home_tv_settings_detail)) { scope.open(SystemSettings.intent(scope.context, Settings.ACTION_SETTINGS)) })
        })
    },
    SettingsPageDef("appearance", R.string.settings_home_appearance_title, R.string.settings_appearance_description) { scope ->
        val idleMinutes = scope.repository.prefs.getInt(MatrixPrefs.IDLE_CLOCK_MINUTES, MatrixPrefs.IDLE_CLOCK_DEFAULT)
        val liveTvShown = scope.repository.prefs.getBoolean(MatrixPrefs.HOME_LIVE_TV_ENABLED, true)
        val glassStyle = GlassSurfaceStyle.fromKey(scope.repository.prefs.getString(MatrixPrefs.GLASS_STYLE, MatrixPrefs.GLASS_STYLE_DEFAULT))
        SettingsPageContent.Actions(listOf(
            SettingAction("Live TV button on Home", "Show the quick Live TV shortcut in the top header bar", checked = liveTvShown) {
                scope.repository.prefs.edit { putBoolean(MatrixPrefs.HOME_LIVE_TV_ENABLED, !liveTvShown) }
            },
            SettingAction(stringResource(R.string.settings_glass_style_title), glassStyle.label, id = "glass-style") { scope.push("glass-style") },
            SettingAction(stringResource(R.string.settings_size_title), stringResource(R.string.settings_appearance_card_size_detail)) { scope.push("size") },
            SettingAction(stringResource(R.string.settings_theme_title), stringResource(R.string.settings_theme_detail)) { scope.push("theme") },
            SettingAction(stringResource(R.string.settings_home_wallpapers_title), stringResource(R.string.settings_appearance_wallpapers_detail)) { scope.push("wallpapers") },
            SettingAction(if (idleMinutes == 0) stringResource(R.string.settings_idle_clock_title_off) else pluralStringResource(R.plurals.settings_idle_clock_title_minutes, idleMinutes, idleMinutes),
                stringResource(R.string.settings_appearance_idle_clock_detail), id = "idle-clock") { scope.push("idle-clock") }
        ))
    },
    SettingsPageDef("glass-style", R.string.settings_glass_style_title, R.string.settings_glass_style_description) { scope ->
        val selectedKey = GlassSurfaceStyle.fromKey(scope.repository.prefs.getString(MatrixPrefs.GLASS_STYLE, MatrixPrefs.GLASS_STYLE_DEFAULT)).key
        SettingsPageContent.Actions(GlassSurfaceStyle.entries.map { style ->
            SettingAction(style.label, style.detail, selected = selectedKey == style.key) {
                scope.repository.prefs.edit { putString(MatrixPrefs.GLASS_STYLE, style.key) }
                scope.back()
            }
        })
    },
    SettingsPageDef("idle-clock", R.string.settings_idle_clock_title, R.string.settings_idle_clock_description) { scope ->
        SettingsPageContent.Actions(listOf(0, 5, 10, 15, 30).map { minutes ->
            SettingAction(if (minutes == 0) stringResource(R.string.settings_idle_clock_off) else pluralStringResource(R.plurals.settings_idle_clock_minutes, minutes, minutes),
                selected = scope.repository.prefs.getInt(MatrixPrefs.IDLE_CLOCK_MINUTES, MatrixPrefs.IDLE_CLOCK_DEFAULT) == minutes) {
                scope.repository.prefs.edit { putInt(MatrixPrefs.IDLE_CLOCK_MINUTES, minutes) }; scope.back()
            }
        })
    },
    SettingsPageDef("channels", R.string.settings_home_channels_title, 0) { scope ->
        val orderPage = OrderPage(stringResource(R.string.settings_channels_order_title), MatrixPrefs.ROW_ORDER,
            HomeRows.sorted(scope.snapshot.allRows, HomeRows.order(scope.repository.prefs, MatrixPrefs.ROW_ORDER)) { it.id }.map { row ->
                val isIptvRow = row.id == MatrixPrefs.LIVE_TV_FAVORITES_ROW || row.id == MatrixPrefs.LIVE_TV_HD_ROW
                OrderEntry(row.id, row.title,
                    app = if (row.id.startsWith("simkl-") || isIptvRow) null else scope.snapshot.apps.find { app -> row.cards.firstOrNull()?.source == app.id },
                    icon = when {
                        isIptvRow -> R.drawable.ic_live_tv
                        row.id.startsWith("simkl-") -> R.drawable.ic_matrix_list
                        else -> null
                    })
            }, visibility = true)
        SettingsPageContent.Actions(
            buildList {
                val nowPlayingShown = MatrixPrefs.NOW_PLAYING_ROW !in scope.repository.prefs.getStringSet(MatrixPrefs.HIDDEN_ROWS, emptySet()).orEmpty()
                val liveTvRowsShown = scope.repository.prefs.getBoolean(MatrixPrefs.HOME_LIVE_TV_ROWS_ENABLED, true)
                add(SettingAction(stringResource(R.string.now_playing_title), stringResource(R.string.now_playing_settings_detail),
                    checked = nowPlayingShown) {
                    scope.repository.rowShown(MatrixPrefs.NOW_PLAYING_ROW, !nowPlayingShown)
                })
                add(SettingAction("Live TV rows on Home", "Show cached Live TV Favorites and Featured HD rows (opens built-in player directly)",
                    checked = liveTvRowsShown) {
                    scope.repository.prefs.edit { putBoolean(MatrixPrefs.HOME_LIVE_TV_ROWS_ENABLED, !liveTvRowsShown) }
                    scope.refresh(false)
                })
                add(SettingAction(stringResource(R.string.settings_channels_choose_apps_title), stringResource(R.string.settings_channels_choose_apps_detail)) { scope.push("sources") })
                add(SettingAction(stringResource(R.string.settings_channels_rows_order_title), stringResource(R.string.settings_channels_rows_order_detail)) {
                    scope.openOrderPage(orderPage)
                    scope.push("order")
                })
                if (!scope.listingsAllowed) add(SettingAction(stringResource(R.string.settings_channels_allow_listings_title), stringResource(R.string.settings_channels_allow_listings_detail)) { scope.allowListings() })
                add(SettingAction(stringResource(R.string.settings_limits_title), stringResource(R.string.settings_channels_cards_per_app_detail)) { scope.push("limits") })
            },
            description = if (scope.listingsAllowed) {
                stringResource(R.string.settings_channels_description_allowed) +
                    " Note: Google TV and YouTube TV keep their live rows private from third-party launchers."
            } else {
                stringResource(R.string.settings_channels_description_required) +
                    " If TV Settings hides this permission, run: adb shell pm grant ${scope.context.packageName} android.permission.READ_TV_LISTINGS"
            }
        )
    },
    SettingsPageDef("limits", R.string.settings_limits_title, 0) { scope ->
        val sources = scope.repository.prefs.getStringSet(MatrixPrefs.SOURCES, emptySet()).orEmpty()
        val sourceApps = scope.snapshot.apps.filter { it.id in sources }
        if (sourceApps.isEmpty()) {
            SettingsPageContent.Actions(
                actions = listOf(
                    SettingAction(
                        stringResource(R.string.settings_channels_choose_apps_title),
                        stringResource(R.string.settings_channels_choose_apps_detail)
                    ) { scope.push("sources") }
                ),
                description = "No source apps are selected for Home channels yet. Choose apps to customize how many cards each row displays."
            )
        } else {
            SettingsPageContent.Menu(
                entries = sourceApps.map {
                    val limit = scope.repository.prefs.getInt(MatrixPrefs.rowLimit(it.id), MatrixPrefs.ROW_LIMIT_DEFAULT)
                    MatrixMenuItem(it.title, pluralStringResource(R.plurals.settings_limits_detail, limit, limit), id = it.id)
                },
                onSelect = { index ->
                    val app = sourceApps.getOrNull(index) ?: return@Menu
                    val old = scope.repository.prefs.getInt(MatrixPrefs.rowLimit(app.id), MatrixPrefs.ROW_LIMIT_DEFAULT)
                    scope.repository.prefs.edit { putInt(MatrixPrefs.rowLimit(app.id), if (old >= MatrixPrefs.ROW_LIMIT_DEFAULT) 4 else old + 4) }
                    scope.refresh(false)
                }
            )
        }
    },
    SettingsPageDef("size", R.string.settings_size_title, 0) { scope ->
        if (scope.repository.safeMode) {
            SettingsPageContent.Actions(
                actions = listOf(
                    SettingAction(
                        stringResource(R.string.settings_safe_mode_active_title),
                        "Card size is locked to ${MatrixPrefs.LIST_COLUMNS_DEFAULT} columns while Safe mode is on. Exit Safe mode in Home settings to customize card size.",
                        isStatus = true
                    )
                ),
                description = "Safe mode uses the default layout (${MatrixPrefs.LIST_COLUMNS_DEFAULT} columns)."
            )
        } else {
            val ioScope = rememberCoroutineScope()
            val sizes = listOf(
                stringResource(R.string.settings_size_large) to stringResource(R.string.settings_size_large_detail),
                stringResource(R.string.settings_size_medium) to stringResource(R.string.settings_size_medium_detail),
                stringResource(R.string.settings_size_compact) to stringResource(R.string.settings_size_compact_detail),
                stringResource(R.string.settings_size_small) to stringResource(R.string.settings_size_small_detail)
            )
            val effective = MatrixSafeMode.effectiveColumns(scope.repository.prefs, false)
            val entries = sizes.menuItems().mapIndexed { index, item ->
                item.copy(selected = effective == index + 3)
            }
            SettingsPageContent.Menu(
                entries = entries,
                onSelect = {
                    val columns = it + 3
                    scope.repository.prefs.edit { putInt(MatrixPrefs.LIST_COLUMNS, columns) }
                    val currentTheme = MatrixLayout.theme
                    if (currentTheme.tileSize != columns) {
                        val updated = currentTheme.copy(tileSize = columns)
                        MatrixTheme.apply(updated)
                        val themeFile = java.io.File(scope.context.filesDir, THEME_FILE_NAME)
                        ioScope.launch(Dispatchers.IO) {
                            if (themeFile.exists()) {
                                runCatching { MatrixTheme.save(scope.context.filesDir, updated) }
                            }
                        }
                    }
                    scope.refresh(false)
                }
            )
        }
    },
    SettingsPageDef("about", R.string.settings_about_title, 0) { scope ->
        val ioScope = rememberCoroutineScope()
        val installedVersion by produceState("", scope.context) {
            value = withContext(Dispatchers.IO) { UpdateCheck.installedVersionName(scope.context) }
        }
        val updateState = remember { UpdateCheckController(scope.context, ioScope) }
        DisposableEffect(Unit) { onDispose { updateState.dispose() } }
        val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(owner, updateState) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) updateState.onResume()
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
        var readingNotes by remember { mutableStateOf<LatestRelease?>(null) }
        val updateUi = updateState.uiState
        // The update row's title, detail and action follow the one UpdateUiState;
        // the row count stays stable (one action row + an optional notes row)
        // so D-pad focus never jumps when the state changes.
        val (updateTitle, updateDetail) = when (val state = updateUi) {
            UpdateUiState.Idle ->
                stringResource(R.string.settings_about_update_title) to
                    stringResource(R.string.settings_about_update_detail)
            UpdateUiState.Checking ->
                stringResource(R.string.settings_about_update_title) to
                    stringResource(R.string.settings_about_update_checking)
            is UpdateUiState.UpToDate ->
                stringResource(R.string.settings_about_update_title) to
                    stringResource(R.string.settings_about_update_up_to_date, state.installedVersion)
            is UpdateUiState.Available ->
                stringResource(R.string.settings_about_update_download, state.release.versionName) to
                    stringResource(R.string.settings_about_update_available, state.release.versionName)
            is UpdateUiState.Downloading ->
                stringResource(R.string.settings_about_update_cancel) to
                    if (state.total != null && state.total > 0) {
                        stringResource(
                            R.string.settings_about_update_downloading,
                            (state.downloaded * 100 / state.total).toInt()
                        )
                    } else {
                        stringResource(R.string.settings_about_update_downloading_unknown)
                    }
            is UpdateUiState.ReadyToInstall ->
                stringResource(R.string.settings_about_update_install) to
                    stringResource(R.string.settings_about_update_ready, state.release.versionName)
            UpdateUiState.Installing ->
                stringResource(R.string.settings_about_update_install) to
                    stringResource(R.string.settings_about_update_installing)
            is UpdateUiState.WaitingForConfirmation ->
                stringResource(R.string.settings_about_update_install) to
                    stringResource(R.string.settings_about_update_waiting)
            is UpdateUiState.Installed ->
                stringResource(R.string.settings_about_update_title) to
                    stringResource(R.string.settings_about_update_installed, state.versionName)
            is UpdateUiState.NeedsUnknownSources ->
                stringResource(R.string.settings_about_update_open_settings) to
                    stringResource(R.string.settings_about_update_needs_sources)
            is UpdateUiState.Error ->
                stringResource(R.string.settings_about_update_retry) to
                    state.message
        }
        val releaseForNotes = when (val state = updateUi) {
            is UpdateUiState.Available -> state.release
            is UpdateUiState.Downloading -> state.release
            is UpdateUiState.ReadyToInstall -> state.release
            is UpdateUiState.NeedsUnknownSources -> state.release
            is UpdateUiState.WaitingForConfirmation -> state.release
            else -> null
        }
        val notes = readingNotes
        if (notes != null) {
            SettingsPageContent.Reader(
                stringResource(R.string.settings_about_update_notes_title, notes.versionName),
                notes.notes
            ) { readingNotes = null }
        } else SettingsPageContent.Actions(
            buildList {
                add(SettingAction(stringResource(R.string.settings_about_data_sources_title), stringResource(R.string.settings_about_data_sources_detail)) { scope.push("data-credits") })
                add(SettingAction(stringResource(R.string.settings_about_licenses_title)) { scope.push("licenses") })
                add(SettingAction(updateTitle, updateDetail, id = "manual-update") { updateState.onRowAction() })
                if (releaseForNotes != null && releaseForNotes.notes.isNotBlank()) {
                    add(SettingAction(
                        stringResource(R.string.settings_about_update_notes_title, releaseForNotes.versionName),
                        id = "manual-update-notes"
                    ) { readingNotes = releaseForNotes })
                }
            },
            description = stringResource(R.string.settings_about_description,
                installedVersion)
        )
    },
    SettingsPageDef("theme", R.string.settings_theme_title, R.string.settings_theme_description) { scope ->
        if (scope.repository.safeMode) {
            SettingsPageContent.Actions(
                actions = listOf(
                    SettingAction(
                        stringResource(R.string.settings_safe_mode_active_title),
                        "Custom theme tokens and theme.json are disabled while Safe mode is on. Exit Safe mode in Home settings to customize your theme.",
                        isStatus = true
                    )
                ),
                description = "Safe mode uses the default theme."
            )
        } else {
            val theme = MatrixLayout.theme
            val effectiveTileSize = if (!theme.fromFile) {
                MatrixSafeMode.effectiveColumns(scope.repository.prefs, false)
            } else {
                theme.tileSize
            }
            val ioScope = rememberCoroutineScope()
            val themeEditLock = remember { Mutex() }
            var themeError by remember { mutableStateOf("") }
            fun applyLoaded(state: ThemeState) {
                if (scope.repository.safeMode) return
                if (state.ignoredReason != null) {
                    themeError = state.ignoredReason
                    return
                }
                themeError = ""
                val previous = MatrixLayout.theme
                MatrixTheme.apply(state)
                // The tileSize token is the LIST_COLUMNS value; Apply makes it live.
                scope.repository.prefs.edit { putInt(MatrixPrefs.LIST_COLUMNS, state.tileSize) }
                if (MatrixTheme.needsDataRefresh(previous, state)) scope.refresh(false)
            }
            fun applyTheme(operation: (ThemeState) -> ThemeState) {
                if (scope.repository.safeMode) return
                ioScope.launch {
                    themeEditLock.withLock {
                        val current = if (!MatrixLayout.theme.fromFile) {
                            MatrixLayout.theme.copy(tileSize = MatrixSafeMode.effectiveColumns(scope.repository.prefs, false))
                        } else {
                            MatrixLayout.theme
                        }
                        val resolved = withContext(Dispatchers.IO) { runCatching { operation(current) } }
                        resolved.fold(onSuccess = ::applyLoaded, onFailure = {
                            themeError = scope.context.getString(R.string.settings_theme_import_failed)
                        })
                    }
                }
            }
            val ignoredReason = themeError.takeIf { it.isNotBlank() } ?: theme.ignoredReason
            SettingsPageContent.Actions(buildList {
                if (ignoredReason != null) {
                    add(SettingAction(stringResource(R.string.settings_theme_ignored_title),
                        ignoredReason, isStatus = true))
                }
                val tokenRows = listOf(
                    Triple("background", R.string.settings_theme_token_background, MatrixTheme.formatColor(theme.background)),
                    Triple("panel", R.string.settings_theme_token_panel, MatrixTheme.formatColor(theme.panel)),
                    Triple("surface", R.string.settings_theme_token_surface, MatrixTheme.formatColor(theme.surface)),
                    Triple("text", R.string.settings_theme_token_text, MatrixTheme.formatColor(theme.text)),
                    Triple("textSecondary", R.string.settings_theme_token_text_secondary, MatrixTheme.formatColor(theme.textSecondary)),
                    Triple("accent", R.string.settings_theme_token_accent, MatrixTheme.formatColor(theme.accent)),
                    Triple("radius", R.string.settings_theme_token_radius, stringResource(R.string.settings_theme_value_dp, theme.radiusDp)),
                    Triple("gap", R.string.settings_theme_token_gap, stringResource(R.string.settings_theme_value_dp, theme.gapDp)),
                    Triple("focusScale", R.string.settings_theme_token_focus_scale, stringResource(R.string.settings_theme_value_scale, theme.focusScale)),
                    Triple("tileSize", R.string.settings_theme_token_tile_size, pluralStringResource(R.plurals.settings_theme_value_columns, effectiveTileSize, effectiveTileSize)),
                )
                for ((token, titleRes, detail) in tokenRows) {
                    add(SettingAction(stringResource(titleRes), detail) {
                        applyTheme { current -> MatrixTheme.save(scope.context.filesDir, MatrixTheme.nextState(current, token)) }
                    })
                }
                add(SettingAction(stringResource(R.string.settings_theme_apply_title),
                    stringResource(R.string.settings_theme_apply_detail), role = MatrixControlRole.Action) {
                    applyTheme { MatrixTheme.load(scope.context.filesDir) }
                })
                add(SettingAction(stringResource(R.string.settings_theme_import_title),
                    stringResource(R.string.settings_theme_import_detail), role = MatrixControlRole.Action) {
                    scope.openDocument(arrayOf(MatrixBackup.MIME_TYPE)) { uri ->
                        if (uri == null) return@openDocument
                        applyTheme {
                            scope.context.contentResolver.openInputStream(uri)?.use { input ->
                                MatrixTheme.import(scope.context.filesDir, input)
                            } ?: throw IllegalStateException("No input stream")
                        }
                    }
                })
                add(SettingAction(stringResource(R.string.settings_theme_reset_title),
                    stringResource(R.string.settings_theme_reset_detail), role = MatrixControlRole.Action) {
                    applyTheme {
                        java.io.File(scope.context.filesDir, THEME_FILE_NAME).delete()
                        ThemeState.defaults()
                    }
                })
            })
        }
    },
    SettingsPageDef("backup", R.string.settings_backup_title, R.string.settings_backup_description) { scope ->
        val ioScope = rememberCoroutineScope()
        val prefs = scope.repository.prefs
        val contents by produceState(null as Pair<Int, Boolean>?, scope.context, prefs) {
            value = withContext(Dispatchers.IO) {
                MatrixBackup.exportPrefs(prefs).size to (MatrixBackup.readThemeJson(scope.context.filesDir) != null)
            }
        }
        var localListing by remember { mutableStateOf<MatrixBackupFiles.Listing?>(null) }
        var backupPages by remember { mutableStateOf<List<MatrixBackupFiles.Cursor?>>(listOf(null)) }
        var localStatus by remember { mutableStateOf("") }
        var localDetail by remember { mutableStateOf("") }
        var localBusy by remember { mutableStateOf(false) }
        fun backupFiles() = MatrixBackupFiles(scope.context.getExternalFilesDir(null), scope.context.filesDir)
        fun snapshot() = MatrixBackup.encode(MatrixBackup.exportPrefs(prefs), MatrixBackup.readThemeJson(scope.context.filesDir))
        fun updateStatus(resource: Int, detail: String = "") {
            localStatus = scope.context.getString(resource)
            localDetail = detail
        }
        fun runBackup(work: suspend () -> Unit) {
            if (localBusy) return
            localBusy = true
            ioScope.launch { try { work() } finally { localBusy = false } }
        }
        suspend fun readBackups(after: MatrixBackupFiles.Cursor?) = withContext(Dispatchers.IO) {
            backupFiles().list(after) { coroutineContext.ensureActive() }
        }
        fun showBackups(pages: List<MatrixBackupFiles.Cursor?>) = runBackup {
            updateStatus(R.string.backup_local_loading)
            val listing = readBackups(pages.last())
            backupPages = pages
            localListing = listing
            updateStatus(when {
                listing.storageUnavailable -> R.string.backup_local_list_failed
                listing.files.isEmpty() && pages.size == 1 -> R.string.backup_local_empty
                listing.files.isEmpty() -> R.string.backup_local_page_empty
                else -> R.string.backup_local_list
            })
        }
        fun restore(read: () -> MatrixBackupData) = runBackup {
            updateStatus(R.string.backup_local_restoring)
            val restored = withContext(Dispatchers.IO) {
                runCatching { MatrixBackup.apply(scope.context, prefs, read()) }
            }
            val count = restored.getOrNull()
            if (count == null) {
                updateStatus(if (restored.exceptionOrNull() is BackupCommitException)
                    R.string.settings_backup_partial_failure else R.string.settings_backup_import_failed)
                scope.notice(localStatus)
            } else {
                scope.notice(scope.context.resources.getQuantityString(R.plurals.settings_backup_imported, count, count))
                scope.recreate()
            }
        }
        SettingsPageContent.Actions(buildList {
            contents?.let { (count, hasTheme) ->
                add(SettingAction(stringResource(R.string.settings_backup_contents_title),
                    pluralStringResource(R.plurals.settings_backup_contents_detail, count, count,
                        stringResource(if (hasTheme) R.string.settings_backup_theme_included
                            else R.string.settings_backup_theme_missing)), isStatus = true))
            }
            add(SettingAction(stringResource(R.string.backup_local_save),
                stringResource(R.string.backup_local_durability), role = MatrixControlRole.Action) {
                runBackup {
                    updateStatus(R.string.backup_local_saving)
                    val saved = withContext(Dispatchers.IO) { runCatching { backupFiles().save(snapshot()) } }
                    saved.fold(onSuccess = { file ->
                        updateStatus(R.string.backup_local_saved, file.absolutePath)
                        scope.notice(localStatus)
                        if (localListing != null) {
                            localListing = readBackups(null)
                            backupPages = listOf(null)
                        }
                    }, onFailure = { failure ->
                        updateStatus(R.string.backup_local_failed, backupFailureDetail(scope.context, failure))
                        scope.notice(localDetail)
                    })
                }
            })
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(SettingAction(stringResource(R.string.backup_download_copy),
                    stringResource(R.string.backup_download_detail), role = MatrixControlRole.Action) {
                    runBackup {
                        updateStatus(R.string.backup_download_copying)
                        val copied = withContext(Dispatchers.IO) {
                            runCatching {
                                backupFiles().copyLatestTo { name, bytes ->
                                    copyBackupToDownloads(scope.context.contentResolver, name, bytes)
                                }
                            }
                        }
                        copied.fold(onSuccess = { path ->
                            if (path == null) updateStatus(R.string.backup_local_empty)
                            else updateStatus(R.string.backup_download_saved,
                                scope.context.getString(R.string.backup_download_location, path))
                            scope.notice(localStatus)
                        }, onFailure = { failure ->
                            updateStatus(R.string.backup_download_failed, backupFailureDetail(scope.context, failure))
                            scope.notice(localDetail)
                        })
                    }
                })
            }
            add(SettingAction(stringResource(R.string.settings_backup_export_title),
                stringResource(R.string.settings_backup_export_detail), role = MatrixControlRole.Action) {
                if (localBusy) return@SettingAction
                scope.createDocument(MatrixBackup.defaultFileName(), MatrixBackup.MIME_TYPE) { uri ->
                    if (uri == null) return@createDocument
                    runBackup {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = backupBytes(snapshot())
                                scope.context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                                    ?: throw IOException("Cannot open the export file")
                            }
                        }
                        updateStatus(if (result.isSuccess) R.string.settings_backup_exported else R.string.settings_backup_export_failed,
                            result.exceptionOrNull()?.let { backupFailureDetail(scope.context, it) }.orEmpty())
                        scope.notice(localStatus)
                    }
                }
            })
            add(SettingAction(stringResource(R.string.settings_backup_import_title),
                stringResource(R.string.settings_backup_import_detail), role = MatrixControlRole.Action) {
                if (localBusy) return@SettingAction
                scope.openDocument(arrayOf(MatrixBackup.MIME_TYPE)) { uri ->
                    if (uri == null) return@openDocument
                    restore {
                        val input = scope.context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the backup")
                        input.use { MatrixBackup.decode(BoundedInput.readText(it, MatrixBackup.MAX_BYTES)).getOrThrow() }
                    }
                }
            })
            add(SettingAction(stringResource(R.string.backup_local_restore),
                stringResource(R.string.backup_local_restore_detail), role = MatrixControlRole.Action) {
                showBackups(listOf(null))
            })
            if (localStatus.isNotEmpty()) add(SettingAction(localStatus, localDetail, id = "local-backup-status", isStatus = true))
            if (backupPages.size > 1) add(SettingAction(stringResource(R.string.backup_local_newer), id = "local-backup-newer") {
                showBackups(backupPages.dropLast(1))
            })
            localListing?.next?.let { next ->
                add(SettingAction(stringResource(R.string.backup_local_older), id = "local-backup-older") {
                    showBackups(backupPages + next)
                })
            }
            localListing?.files.orEmpty().forEach { file ->
                add(SettingAction(file.name, file.absolutePath, id = file.absolutePath) {
                    restore { backupFiles().read(file) }
                })
            }
        })
    }
)

private fun backupFailureDetail(context: Context, failure: Throwable): String = when (failure) {
    is BackupSizeException -> context.getString(R.string.backup_size_failed)
    is SecurityException, is AccessDeniedException -> context.getString(R.string.backup_access_failed)
    is IOException -> failure.localizedMessage ?: context.getString(R.string.backup_storage_failed)
    else -> context.getString(R.string.backup_data_failed)
}

internal fun matrixHomeSettingsPage(id: String): SettingsPageDef? =
    matrixHomeSettingsPages.firstOrNull { it.id == id }

@Composable
internal fun MatrixSettingsPage(def: SettingsPageDef, scope: MatrixSettingsPageScope) {
    DisposableEffect(def.id) {
        val cancelPending = MatrixSaf.cancelPending
        onDispose { cancelPending?.invoke() }
    }
    val content = def.build(scope)
    val title = stringResource(def.titleRes)
    val description = content.description
        ?: if (def.descriptionRes != 0) stringResource(def.descriptionRes) else ""
    when (content) {
        is SettingsPageContent.Reader -> MatrixReleaseNotesScreen(content.title, content.text, content.back)
        is SettingsPageContent.Actions -> SettingsPage(title, description, content.actions, scope.back)
        is SettingsPageContent.Menu -> MatrixMenu(title, content.entries, scope.back, description, content.onSelect)
    }
}
