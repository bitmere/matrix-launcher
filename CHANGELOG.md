# Changelog

## 3.5.16 — stable

- **App info on long press & smoother remote-hold navigation**:
  - Added an **App info** option to the app long-press menu for user-installed apps alongside **Uninstall app** (when firmware provides an App info screen), making force stop, cache clear, and permissions one click away.
  - Added zero-recomposition `Modifier.dpadRepeatThrottle` on Home (`80 ms` horizontal / `112 ms` vertical via `native.eventTime`, passing first presses straight through) to keep held D-pad scrolling smooth on TV GPUs.
  - Folded long-press (`380 ms` hold, orphan-`UP` guard, cancel on focus loss) and press feedback directly into `CardFocusInputNode`, removing the duplicate `tvCardClickable` wrapper on `MatrixFocusCard` and replacing `SELECT_KEYS` array lookups with a direct `when` check.
  - Shared one row-level `rememberShimmerAlpha` clock only while posters in that row are loading, stopped `"See all"` cards from recomposing their outer `MatrixMediaCard` on focus, and switched `WarmNextPoster` to a memory-cache check plus non-blocking `enqueue(...)` (local cache only).
  - Removed dead `cardFocusMotion` / `rememberCardProgress` APIs and unused `ClassicCard` leftovers from `MatrixCards.kt` and `MatrixFocusMotion.kt`, and added focused tests for press/long-press/orphan-`UP` and repeat throttling.

## 3.5.15 — stable

- **Lightweight zero-recomposition card focus (fixes missing Media Row border & Favorites jank)**:
  - Replaced `GlidingGlowFocusRing` (which exited early on unpositioned row entry and spiked Favorites `p50` to `32 ms`) and TV Material `ClassicCard` with a lean `MatrixFocusCard` `Modifier.Node` chain (`MatrixCardFocus.kt`, inspired by NuvioTV's `LightweightCard`, written fresh).
  - Keeps `.focusable(interactionSource = null)` outside the scale layer, elevates focused `zIndex` (`0.5f`), eases scale with `CubicBezierEasing(0f, 0f, 0.2f, 1f)` (`280 ms` in / `140 ms` out), and draws cached 2-ring luminous halo → content → crisp concentric `1.dp`-offset rim inside the artwork's single draw pass (zero extra `RenderNode`s, zero `LaunchedEffect` lag, zero missing borders on any row).

## 3.5.14 — stable

- **Smooth gliding glowing focus border across Favorites and media rows**:
  - Added `GlidingGlowFocusRing` inside `MatrixFocusRow`: one shared luminous 2-ring feathered halo + diagonal specular rim that smoothly glides and morphs all four edges and primary/secondary glow colors in one critically-damped `540f / 1f` spring (matching Top Quick Actions smoothness while preserving vivid app-brand glow colors).
  - Tracks live card bounds on every draw frame via `localBoundingBoxOf(child, clipBounds = false)` and `LazyListState` scroll ticks — zero mid-scroll jumps and exact alignment with scaled cards (including captioned posters).
  - Skips mounting the 2 per-card `ArtworkFocusLayer` RenderNodes for cards inside `MatrixFocusRow` (cutting GPU `Scratch RenderTarget` bloat dramatically; standalone Search/Apps grids keep per-card glowing borders).

## 3.5.13 — stable

- **Smoother, zero-lag card border handoffs across Favorites and media rows**:
  - Replaced `LaunchedEffect` focus routing and `collectIsPressedAsState()` snapshot reads with a single zero-recomposition `cardFocusMotion` `Modifier.Node` (`CoroutineStart.UNDISPATCHED`) so card zoom and glowing borders start together on frame 0.
  - Kept both `ArtworkFocusLayer` nodes permanently mounted with `graphicsLayer` alpha so D-pad moves trigger zero Compose node mount/unmount churn or DisplayList rebuilds (HWUI skips `alpha == 0f` layers).
  - Tuned the symmetric critically-damped focus spring to `700f / 1f` for faster, zero-overshoot transitions.
- **Build, CI & test warning cleanup**:
  - Upgraded Gradle wrapper from `9.5.0` to `9.9.4` (with verified SHA-256) and replaced deprecated Groovy space-assignment syntax in `app/build.gradle` (plus matching `tools/test_release_gate.py` assertion).
  - Set `cache-provider: basic` on `gradle/actions/setup-gradle` in `ci.yml` and `release.yml` to use open-source `actions/cache` and remove the proprietary enhanced-caching notice.
  - Migrated all 5 Compose UI test files to `androidx.compose.ui.test.junit4.v2.createComposeRule`.

## 3.5.12 — stable

- Card borders now fade and scale together when you move between Favorites, movies, shows and Live TV.
- Left and Right stay within the current row, including rows with a single card. Held Up and Down presses resume after scrolling settles.
- Home prepares upcoming rows earlier and avoids drawing hidden focus borders.

## 3.5.11 — stable

- **Restore smooth glowing per-card focus borders across Favorites and media rows**:
  - Restored `ArtworkFocusPair` and `ArtworkFocusLayer` (cached `SweepGradient` rim + 2-ring feathered halo animated purely on `graphicsLayer` alpha) on Favorites apps, Edit favorites, and every movie, show, and Live TV row so every border scales and glows inside the card's own layer.
  - Removed the shared `LightweightDockFocusRing` overlay that snapped size independently of position, jumped mid-scroll, reset across row changes, and lagged 1 frame behind card scale.
  - Restored crisp zero-overshoot `v3.5.7` focus springs (`ArtworkFocusPair`: `700f / 1f`, `MatrixFocusMotion`: `600f / 1f`) while keeping `v3.5.9` concentric `1.dp` artwork alignment, `v3.5.8` unified Liquid Glass Toolbar and Favorites dock with wallpaper-lit rims, smooth `380 ms` wallpaper dissolves, auto-AOT, `Shuffle wallpapers`, `RGB_565` wallpapers/Cinema backdrops, `Glass style`, and `v3.5.10` `Clear`/`Opaque` blur-skipping.

## 3.5.10 — stable

- **Unified zero-overshoot flowing borders across Favorites AND every Media row**:
  - Replaced per-card dual fading `ArtworkFocusLayer` RenderTargets inside `MatrixFocusRow` with one shared `LightweightDockFocusRing` overlay gliding smoothly across every movie, show, and Live TV row (`ownFocusRing = true`; Favorites dock keeps `ownFocusRing = false`).
  - Eliminated the 1-frame `LaunchedEffect` focus lag by tracking exact artwork bounds synchronously inside `onFocusChanged`.
  - Switched `MatrixFocusMotion` and `LightweightDockFocusRing` to critically-damped `spring(stiffness = 500f, dampingRatio = 1.0f)` and animated the ring's `scale` on the exact same curve as the card — zero overshoot, zero border-card collision wobble.
- **Skip wasted CPU blur & pixel scans in `Clear glass` / `Opaque` mode**:
  - `rememberMatrixGlassSource` now skips `wallpaperBlur`, `homeWallpaperMap`, and `saveFrost` when `Glass style` is `Clear` or `Opaque`, eliminating background stalls mid-border-glide on Cinema card moves while preserving ambient edge light and smooth `380 ms` dissolves.

## 3.5.9 — stable

- **Concentric, TV-standard focus border & motion across Favorites apps and media cards**:
  - Tracked the exact painted artwork rectangle (`glassArtworkTarget`) inside each favorite card instead of the outer `ClassicCard` slot, eliminating the wide horizontal gap caused by `2:1` inset fitting vs `16:9` banner artwork.
  - Aligned both `LightweightDockFocusRing` and `ArtworkFocusLayer` stroke centers to `focusOutlineOffset + focusOutlineWidth / 2` with matching concentric corner radius (`cardCorner + offset`) so the inner edge of the `2.dp` border sits cleanly `1.dp` outside every card on all 4 sides (zero corner overlap on bright icons like YouTube/TizenTube).
  - Replaced the flat single-color dock border with a cached diagonal specular gradient rim and subtle 2-ring feathered halo gliding purely on `graphicsLayer`.
  - Tuned focus springs to responsive tvOS/Android TV feel (`stiffness = 420–440f`, `damping = 0.84–0.86f`) and lifted `Clear`/`Frosted` dock rim alphas slightly so both bars read cleanly over dark wallpapers too.

## 3.5.8 — stable

- **Smooth wallpaper crossfades (no more sudden image snaps)**:
  - Fixed `restoreCachedStatic` in `MatrixGlassSource.kt` immediately snapping `fraction` to `1f` when returning from a Cinema backdrop to Favorites.
  - Shared a frame-paced `380 ms` cubic dissolve (`animateWallpaperFade`, per-frame delta clamped to `50 ms`) across both Cinema swaps and returning to the static wallpaper.
- **Unified Liquid Glass on Favorites & Toolbar with wallpaper-lit edges**:
  - Unified `HomeChrome` (Toolbar / Now Playing) and `HomeDockGlass` (Favorites dock) onto the same neutral smoked Liquid Glass surface (`Frosted` / `Clear` / `Opaque`), eliminating the `28%` muddy orange/brown fill bleed and fixing the `Frosted glass` solid-black dock regression.
  - Added `luminousGlassLight` (high-key, saturation-capped specular tint from the active wallpaper/image) to the Fresnel rim light and flowing focus pill/ring on **both** bars so light follows the image color cleanly.
- **Flowing sliding focus border on Favorites dock & softer card flow**:
  - Added a single shared sliding focus border (`LightweightDockFocusRing`) inside `HomeDockGlass` moving purely on `graphicsLayer` (`translationX`/`translationY`/`alpha`, `spring(stiffness = 340f, dampingRatio = 0.88f)`) — matching the Toolbar's smooth pill glide.
  - Softened `MatrixFocusMotion` scale and `ArtworkFocusPair` fade springs (`360f` / `0.90–0.92f`) and removed the `90 ms` mid-fade border hue flash on media cards.
- **Automatic AOT fast mode after updates**:
  - Added `com.matrix.launcher` to `AotOptimizationManager.TRACKED_PACKAGES` and triggered `compileSelfIfNeeded` on `MY_PACKAGE_REPLACED` (via `HomeRecovery`) and once per updated version on launch when local ADB (`127.0.0.1:5555`) is authorized. Updated `AOT Performance` settings to show Matrix Launcher's DEX status.
- **Wallpaper shuffle toggle (`Wallpapers → Shuffle wallpapers`)**:
  - Added `MatrixPrefs.WALLPAPER_SHUFFLE` (default On, saved in backups via `BackupSchema`) so you can switch between random non-repeating shuffle and in-order sequential rotation.

## 3.5.7 — stable

- **Eliminate focus-halo animation storm & isolate RenderNode alpha**:
  - Replaced `rememberMatrixFocusRotation`'s `160 ms` wait, `1400 ms` 60 fps sweep, and infinite `5 s` loop with a static `0f` luminous rim (eliminates ~84 full-screen redraws per D-pad click).
  - Updated `ArtworkFocusLayer` in `MatrixCards.kt` to record the halo/rim once via `drawWithCache` and animate fades strictly on GPU compositor alpha (`graphicsLayer { alpha = ... }`), eliminating per-frame `SweepGradient` re-rasterization.
- **Simplify Favorites dock glass & halve wallpaper GPU bandwidth**:
  - Removed `rememberToolbarWarp` and the radial `reflection` gradient overdraw from `HomeDockGlass` in `MatrixGlassSurface.kt`, keeping static pre-blurred frost and the hairline Fresnel rim.
  - Allocated opaque wallpapers, dimmed copies, JPEG hold loads, and Cinema `1280×720` backdrops as `RGB_565` with `DITHER_FLAG` (cutting full-screen GPU texture memory and bandwidth in half while keeping `loadFrost` at `ARGB_8888`).
- **Add Monet-style `Glass style` setting (`Settings -> Appearance -> Glass style`)**:
  - Choose between **Frosted glass** (default, pre-blurred static frost), **Clear glass** (translucent tinted glass with a crisp light rim, zero blur blit), and **Opaque** (solid matte surface for maximum speed on low-power TVs). Saved in backups via `BackupSchema`.

## 3.5.6 — stable

- **Keep Liquid Glass strictly on Favorite apps dock for locked 60 fps Home**:
  - Replaced Toolbar (`Search`, `Live TV`, `Inputs`, `Connected`, `Refresh`, `All apps`, `Settings`) and `NowPlayingCard` warped Liquid Glass + 4-gradient `BitmapShader` `QuickActionLens` with a sleek translucent dark pill (`0.5dp` hairline rim) and a pure `graphicsLayer` circular focus pill (`~0.1 ms` GPU, zero warp bitmap or nested gradient redraws).
  - Kept real frosted **Liquid Glass** exclusively on the **Favorites dock** (`HomeDockGlass`), removing per-frame animated `FocusLight` radial gradients from the dock pill.
  - Replaced per-pixel AGSL `RuntimeShader` card glow (`atan`/`sin`/`exp`) with the fast cached 2-ring feathered halo stroke in `MatrixButton.kt`.

## 3.5.5 — stable

- **Fix real-TV `FULL` Liquid Glass & Cinema backdrop GPU stalls**:
  - Removed per-frame Gaussian `Modifier.dropShadow` blur on `HomeGlass` (`Toolbar`, `HomeDockGlass`, `NowPlayingCard`), eliminating repeated offscreen RenderTarget thrash whenever `FocusLight`/`QuickActionLens` animate (the directional Fresnel rim keeps clean separation).
  - Capped widescreen Cinema hero backdrop decode width at `1280×720` (2.25× smaller bitmap, GC, blur, and GPU upload pressure vs. `1920×1080`) with a `420ms` settle delay.
  - Crossfade pre-dimmed `outgoingBaked → targetBaked` bitmaps directly in `MatrixBackdrop` (skips the full-screen `dimPaint` shader pass on every transition frame) and tightened crossfade duration from `480ms` → `280ms`.

## 3.5.4 — stable

- **Eliminate Home Favorites ↔ Cards, horizontal glide & toolbar GPU jank**:
  - Debounced `MatrixAppearance.focusApp(color)` through the shared `90ms` `MutableStateFlow` and skipped equal-palette updates so rapid D-pad moves never churn the backdrop or Toolbar glass.
  - Scaled ambient radial backdrop textures to `<= 640×360` (4× less GPU bandwidth under bilinear filtering + dithering, preserving `BackdropQuality.size()` tests), removed mid-animation `BackdropTextures.snapshot(...)` bitmap allocations, coalesced at `90ms`, and tightened fade to `220ms`.
  - Added a `220ms` settle debounce before clearing the Cinema hero frame + a 1-entry `CachedStaticWallpaper` memory cache so bouncing back to Favorites never re-decodes, re-bakes, or re-blurs the static wallpaper.
  - Moved live `MatrixAppearance.palette?.primary` tint reads on `HomeChrome` (Toolbar & Now Playing) from composition into draw-phase `fillForFrame`.
  - Optimized `MatrixScrollEdges` to cache layout offset once and use a single-pass gradient fade when no decoded photo wallpaper is active (avoids two `saveLayer` + full backdrop redraws per scroll frame).
  - Reduced non-AGSL halo fallback rings from `4` → `2` and restricted the infinite ambient glow-rotation loop to `MatrixMaterialQuality.FULL` GPUs so Mali-G52/STATIC TVs settle completely idle.

## 3.5.3 — stable

- **Cohesive skeleton loading everywhere**: added reusable reduced-motion-safe `ShimmerPlaceholder`, `ShimmerCardGrid`, and shared-clock `rememberShimmerAlpha` primitives (`ui/components/MatrixUiPrimitives.kt`). Applied card/grid skeletons matching final geometry to **first-load Home Favorites dock & row**, **individual poster/media cards**, **SIMKL / Channel Lists**, **Device Pictures**, **App Grid**, **Live TV channel grid** (with `Crossfade` keyed by state kind so typing never flickers), and **AI Search suggestion chips**.
- **Centralized design tokens**: extracted static semantic badge, overlay, aurora orb, and optical Fresnel color tokens into `ui/theme/Color.kt` (zero hardcoded `Color(0x...)` literals left in feature screens), Outfit typography into `ui/theme/Type.kt`, and spacing constants into `ui/theme/Spacing.kt` while keeping `theme.json` customization intact.
- **State, 120fps list & focus polish**: added sealed `IptvFeedState` (`Loading`/`Content`/`Empty`/`Error`) with unit tests (`IptvUiStateTest`), `rememberSaveable` for active Live TV source/query/filter/drawer tab, lifecycle-aware `collectAsStateWithLifecycle()` on Home & Cinema, `contentType` + `key` on all remaining lazy lists, memoized channel monograms/providers/cinematic pref, `inSampleSize` bounds cap (`1920×1080`) on `WallpaperHoldCache.load`, subtle haptic feedback helper (`rememberMatrixHaptics`), and `DPAD_LEFT → Guide` on player error card buttons.

## 3.5.2 — stable

- **Fix Home button stuck during Live TV playback**: `goHome()` now clears `iptvPlayback = null`, so pressing **Home** while watching IPTV always returns to the Home screen immediately instead of leaving the player Dialog stuck on top.
- **Fix Back button reliability in Live TV player**: handle `KEYCODE_BACK`/`KEYCODE_ESCAPE` directly in `onPreviewKeyEvent` alongside `BackHandler`, dynamically enable `DialogProperties(dismissOnBackPress = !iptvOverlayOpen)` when no overlay is open (so Android 14 predictive back always exits playback cleanly), and exit directly on `Back` when no drawer/modal is open.
- **Reliable `Left → Guide` & drawer focus**: pressing **Left** on the leftmost `Play/Pause` button while the HUD is visible now also opens the **`Channel Guide`** drawer immediately (not only when the HUD is hidden). Fixed `Channel Guide` initial scroll/focus when a tab/search filter hides the currently playing channel (falls back cleanly to the `Search channels…` box).

## 3.5.1 — stable

- **Prevent accidental channel switches in Live TV player**: pressing **Up** or **Down** when the HUD is hidden now safely reveals playback controls instead of switching channels (use `CH+`/`CH-`, `Prev`/`Next`, `0–9`, or `Guide` to change channels). Updated top-right hint to `"Left: Guide · Down/OK: Controls · CH+/-"`.
- **Faster in-player channel search & Guide access**: moved **`Guide`** directly next to **`Play/Pause`** at the front of the bottom bar (instead of at the far right end) and added a **`Search channels…`** box directly inside the **`Channel Guide`** drawer so you can search live channels without exiting playback.

## 3.5.0 — stable

- **Custom HTTPS image URL wallpapers**: add **Wallpapers → Add from image URL** to download any single direct `https://` JPG, PNG, or WebP image into the offline collection for rotation and Liquid Glass frost.
- **Public XML RSS wallpaper feeds**: add **Wallpapers → Add from RSS feed** using Android's built-in streaming `XmlPullParser` (`enclosure`, `media:content`, `media:thumbnail`, `<img src>`) to fetch up to 5 HTTPS images per refresh from any user-supplied public XML feed (zero hardcoded scraping).
- **Official 4K API wallpaper sources**: add **Wallpapers → 4K API wallpapers** supporting **Wallhaven** (no key required for SFW `16:9` search), **Unsplash** (user Access Key), and **Pexels** (user API Key). Keys remain local on device; downloads cap cleanly inside the 20-image offline collection.

## 3.4.0 — stable

- **DTH Live TV redesign & tabbed slide-over filter drawer**: replace the cramped permanent sidebar and buried floating `↑ Filters` button with always-reachable top **Source** and **Filter/Category** strips (`All channels`, `HD / 1080p+`, `Favorites`, `Recent`, `HTTPS only`, categories) above a full-width 2-column grid with non-truncating channel titles (badges moved to line 2 when EPG is absent). From any row (even row 100+), press **Left** on column 1, **Menu**, or **Filters** to open the sleek tabbed slide-over drawer (`Sources | Filters | Groups`), or press **Back** to jump straight to `All channels` (fixed focus-before-scroll bug).
- **DTH player upgrade & ambient screensaver fix**: plain-English labels (`Prev / Pause / Next / Last / Mute / Audio / Info / ★ Fav / Guide` — removed `"zap"` jargon), stronger gradient scrims over bright news tickers, **numeric channel entry (`0–9`)** with `CH ###` overlay (disabled while modals are open; cleared on Back), **Last/Recall channel**, **recent-channel MRU tracking**, and a **filterable Channel Guide drawer** (`All / HD / Fav / Recent`). Fixed ambient screensaver / idle clock triggering during playback by applying `view.keepScreenOn = true` + `FLAG_KEEP_SCREEN_ON` directly to the player's focused `Dialog` window (`DialogWindowProvider`) and reporting `page=iptv-player`.
- **4 more verified HTTPS playlists (41 total)**: added `PiShow India · HD & Telugu` (`92` ch, `48` HD/720p+ incl. Telugu news/devotional), `Doordarshan India` (`35` ch incl. HD), `The Roku Channel (FAST)` (`263` ch), and `Tubi Live TV (FAST)` (`177` ch + `tubi_epg.xml` EPG mapping). Enabled PiShow and Doordarshan by default.
- **Live TV rows on Home**: added zero-network-I/O cached **`Live TV · Favorites`** and **`Live TV · Featured HD`** rows with uniform `16:9` logo tiles, crisp `LIVE` badges, monogram fallbacks when logos are missing, direct `IptvPlayerScreen` launch, auto-refresh when favorites change, and a **"Live TV rows on Home"** toggle in **Settings → Home channels**.
- **TV listings diagnostics**: added `TvFeed.publishedCounts(context)` so **App channels on Home** shows which apps actually publish shared Android TV rows (`· N rows` / `· none`), `READ_TV_LISTINGS` grant status + ADB hint when denied, and an honest note about Google TV / YouTube TV exclusivity.
- **Pre-Android 12 Liquid Glass & ambient artwork consistency**: unlocked pure-CPU `ToolbarWarpBackend.CPU` for **API 26–30** (Android 8–11 TVs) while keeping low-RAM/Safe mode on `CHEAP`/`SOLID`. Fixed opaque dark-slab fallback on `HomeChrome` (`Toolbar` and `NowPlayingCard`) when no photo wallpaper is set so all Home glass surfaces share the same translucent tint, Fresnel hairline rim, reflection, and focus glint as `HomeDockGlass`.
- **Performance & cold-start polish**: added in-memory parsed playlist caching (`ConcurrentHashMap` keyed by source ID + file mtime), bounded `ImageRequest` logo decoding (`96×68` grid / `120×120` player HUD, `RGB_565`), `LazyLayoutCacheWindow` + `contentType` recycling on Live TV lists, deduplicated `News · News` metadata labels, async daemon `HomeArtwork.writeDisk(...)`, disk-only artwork warm-up for all installed apps, and soft `#FF090B10` launch `windowBackground`.

## 3.3.0 — stable

- **2-pane Live TV browser & high-contrast focus pills**: redesign `IptvScreen` into a compact TiviMate/NuvioPlusIPTV-style 2-pane layout — single-row top bar (Back, `Live TV`, Search, Sort, Refresh, Sources), left sidebar (`Sources`, `Filters`, `Categories`), and a much taller 2-column channel grid showing 12–16 channels at once with focus-aware dark-on-light `1080p`/`HD`/`HTTP`/`GEO` badges when a card is focused white.
- **Unified Audio & Subtitles (`Audio/CC`) track picker**: add `C.TRACK_TYPE_AUDIO` track discovery and selection (`TrackSelectionOverride` + persisted `MatrixPrefs.IPTV_AUDIO_LANG`) alongside Subtitles (`CC`) in a clean 2-column overlay showing **only the real audio and subtitle tracks present in the current stream** (with codec/channel layout and clear empty/single-track messages).
- **In-player quick channel drawer**: press **`Channels`** on the compact 8-pill bottom bar or **`Left`** while the HUD is hidden (or `GUIDE`/`LIST` key) to slide out a translucent channel drawer right over live playing video — zapping without stopping playback.
- **Streaming XMLTV EPG ("Now / Next" guide)**: add Android-free `IptvEpg` + streaming `XmlPullParser` / gzip `IptvEpgRepository` (`6 h` disk cache, auto-reads `#EXTM3U url-tvg` plus verified `Samsung TV Plus · India`, `Pluto TV`, `Plex`, and India `epgshare01` `IN4`/`IN1` feeds). Shows **Now playing** + live progress bars in the 2-pane grid, drawer, HUD, and `Stream info`, with an **EPG guide: ON/OFF** toggle in **IPTV sources**.
- **Opt-in HTTP (cleartext) IPTV playback**: add `res/xml/network_security_config.xml` permitting OS-level cleartext so user-selected `http://` IPTV streams can play directly in ExoPlayer, while keeping HTTP **OFF by default** behind `MatrixPrefs.IPTV_ALLOW_HTTP` (toggleable in **IPTV sources → HTTP streams: ON/OFF**, or one-tap **Allow HTTP & play** directly on an HTTP channel card). HTTP playlist fetches are also blocked until opted in, and stream info clearly labels unencrypted HTTP.
- **14 more verified free-to-air `iptv-org` playlists (1,083 live channels)**: expand the built-in catalog from 23 to 37 non-empty verified playlists with **Malayalam** (`86`), **Kannada** (`31`), **Bengali** (`93`), **Marathi** (`23`), **Animation** (`183`), **Business** (`80`), **Weather** (`19`), **Auto** (`33`), **Lifestyle** (`162`), **Cooking** (`60`), **Travel** (`66`), **Relax** (`14`), **Science** (`23`), and **Education** (`210`). (Any external `.m3u`/`.m3u8` URL, including custom HTTP playlists, can be added via **IPTV sources → Add M3U URL** without extra gating.)
- **Nuvio / FOSS Media3 IPTV playback tuning**: configure `DefaultLoadControl` for fast channel zapping and rebuffer resilience (`15 s` min / `50 s` max / `2.5 s` playback / `5 s` rebuffer) and clarify `ERROR_CODE_PARSING_MANIFEST_MALFORMED` and cleartext-error messaging.

## 3.2.18 — stable

- **Visible playback info & reliable remote controls**: switch `IptvPlayerScreen` to `SURFACE_TYPE_TEXTURE_VIEW` inside an edge-to-edge full-screen `Dialog` so the HUD, info panel, subtitles, buffering pill, and error cards render reliably above video on every Android TV compositor; fix HUD auto-hide focus loss so `OK`, `Left`/`Right`, `Info`, `Menu`, `Captions`, and media keys always wake controls; add live ExoPlayer stream metadata (resolution, FPS, video/audio codec, channel layout, subtitle count, wall clock, and a toggleable **Info** panel).
- **Instant return to search & filters**: pressing `Back`, `Menu`, or `Search` while scrolled down in **Live TV** or **IPTV sources** jumps straight back to the top and focuses the search/filter bar instead of exiting the screen, accompanied by a compact **↑ Filters** shortcut button whenever scrolled.
- **Clarity-first sorting, richer 2-column grid & stream headers**: parse M3U resolution/quality tags (`4K`, `1080p`, `720p`, `HD`, `576p`, `480p`, `396p`, `360p`, `SD`), `[Geo-blocked]` / `[Not 24/7]` flags, `tvg-chno`, and `#EXTVLCOPT` (`http-user-agent` / `http-referrer`, applied per stream in ExoPlayer and external player intents); default to **1080p+ first** clarity sorting with one-tap cycling (`1080p+ first` → `A–Z` → `Favorites`); add an **All enabled** combined source view, **HD / 1080p+** and **Hide HTTP/Geo** filter chips, and a denser 2-column channel grid showing clean names, quality/status badges, and source labels.

## 3.2.17 — stable

- **Telugu, Movies & FAST IPTV sources**: expand the curated free-to-air catalog to 23 verified HTTP-200 playlists including **Telugu** (`iptv-org` `tel.m3u`, 69 channels), **Samsung TV Plus · India** (204 channels), **Movies** (`iptv-org` + Free-TV curated), **Pluto TV** (466 channels), **Plex Live TV** (703 channels), **Samsung TV Plus · US** (593 channels), **Hindi**, **Tamil**, **Series**, **Classic**, and **Comedy**. Default enabled: Telugu, Samsung TV Plus · India, Movies (both), and News.
- **Per-source enable/disable toggles, language/category filters & quick switcher**: filter playlists in **IPTV sources** by **Language** (`Telugu`, `Hindi`, `Tamil`, `English`, `Multi`) and **Category** (`Movies`, `TV & FAST`, `News`, `Sports`, `Entertainment`, `Music`, `Kids`, `Documentary`, `Regional`, `General`), press OK on any playlist to toggle it `ON` / `OFF`, and switch between enabled sources right inside **Live TV** via the source chip bar (`Sources (enabled/total)`).
- **Improved HLS playback compatibility & subtitles**: pass `MimeTypes.APPLICATION_M3U8` for `.m3u8` and extension-less FAST redirectors (`jmp2.uk/stvp-*`, `jmp2.uk/plu-*`), automatically retry as HLS on `ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED`, fix `.focusable()` remote wake-up when the HUD is hidden, and add a pure-Compose **Subtitles (`CC`)** renderer + language picker (`Off`, live stream tracks, plus persisted preferred language defaults for English, Telugu, Hindi, and Tamil).

## 3.2.16 — stable

- **IPTV Live TV & free-to-air sources**: add an Android-free M3U/M3U8 parser in `core` (filtering out non-stream web pages, deduplicating URLs, capped at `2500` channels) bundled with 12 verified public free-to-air playlists (`Free-TV`, `iptv-org` News/Movies/Sports/Entertainment/Music/Kids/Documentary, India/US/UK, and Global Index) plus custom HTTP/HTTPS M3U URL support.
- **Built-in pure-Compose live player**: add Media3 ExoPlayer `1.11.2` + `PlayerSurface` (`SURFACE_TYPE_SURFACE_VIEW`, zero `AndroidView`) with cross-protocol HTTP redirects, TV `User-Agent`, D-pad/channel-button zapping, auto-hiding HUD (`Prev`, `Play/Pause`, `Next`, `Mute`, `Favorite`, `External player`, `Channels`), `FLAG_KEEP_SCREEN_ON`, lifecycle pause/release, auto-focused `Retry` on errors, and cleartext-HTTP fallback hint.
- **Live TV browser & entry points**: add channel search, `All`/`Favorites`/group filter chips, monogram fallback behind logos, hold-OK favoriting, `6 h` disk caching with offline stale fallback, Home header **Live TV** shortcut (toggleable in Settings → Appearance), `Live TV (Free IPTV)` in Inputs, `Live TV & IPTV` in Home settings, and breadcrumbs.

## 3.2.15 — stable

- **No glass flash or color shift across Settings & dialogs**: keep `HomeDockGlass`'s prepared `ToolbarWarpFrame` alive (no longer tearing down and recycling it when `LocalMatrixSurfaceVisible` turns `false`) and keep `HomeChrome`'s rendered warp treatment intact while an in-app dialog covers Home (`ON_STOP` still parks frost when leaving the app).
- **Instant cold-start glass without black-slab flash or double overdraw**: remove the `0f → 1f` opaque `solidFallback` fade overdraw in `homeGlass` (restoring `7 ms`-class GPU draw times), keep frost visible during the brief initial `frostTone` solve (`0.36` tint instead of `0.68` opaque black), and reserve `HomeDockGlass`'s single-row minimum height so Favorites never collapses or jumps vertically on cold start.

## 3.2.14 — stable

- **Instant cold-start wallpaper & frost cache**: extend `WallpaperHoldCache` to persist the `854×480` frosted bitmap, ambient `WallpaperAnalysis`, and compact binary `HomeWallpaperBounds` alongside the sharp frame (skipping redundant JPEG re-saves when the file stamp matches); seed `MatrixGlassSource.size` from `displayMetrics` so cache restore starts immediately; move `bakeWallpaperDim` off the UI draw thread onto `Dispatchers.Default`; read frost pixels once in `measureWallpaperBounds`; and pair `decodeStarted()` / `decodeFinished()` on both cache hits and fresh decodes.
- **Seamless Liquid Glass reveal**: add a zero-allocation `320 ms` `FastOutSlowInEasing` crossfade from the opaque fallback backing to frosted/warped glass, Fresnel rim, and reflection (no `saveLayer` or extra render targets), and remove the artificial `140 ms` delay on initial dock lens preparation.
- **Instant Favorites & disk-cached app icons**: persist `{ id, title }` favorites in `home-startup-favorites.json`, initialize `ComposeHomeActivity.loading = true` so `Edit favorites` never flashes before load completes, restore cached favorites immediately during `onCreate()` without blocking subsequent local TV-channel rows, and add a version/timestamp-validated disk cache with per-package locks and disk-only cold-start preload to `HomeArtwork` to eliminate staggered icon pop-in and `ApkAssets` GC churn.

## 3.2.13 — stable

- **Codebase organization & cleanup**: organize all 130 `com.matrix.launcher` source files into feature directories (`glass/`, `home/`, `search/`, `settings/`, `updater/`, `ui/`) while preserving package compatibility, manifest components, legacy bridges, and preferences; unify vertical and horizontal scroll-edge fades into one shared `scrollEdgeFade` helper; reuse `BoundedCache` in `CinematicHome`; fold tiny single-purpose helper files (`MatrixAccountNavigation.kt`, `SearchOperation.kt`) into their owners; and archive 52 older completed `openspec/changes/` folders into `openspec/archive/`.
- **Backdrop memory hygiene**: clear `bakedBitmap` / `bakedSource` / `bakedDim` in `MatrixBackdropState` when the decoded wallpaper is cleared or the viewport resets so stale dimmed bitmaps never linger in memory.

## 3.2.12 — stable

- **Search & AI Discovery glass polish**: remove the double-darkened `panelMaterial.fillStops` background from `MatrixAiResultSummary` and `SearchProgressGlass` so AI summaries and live streaming progress cards blend cleanly over the blurred wallpaper with soft frosted glass (`onSurface` 8% tint), rounded `12 dp` corners, comfortable padding, smooth `animateContentSize()`, a visible `More` / `Less` cue, and scroll-edge masking only while expanded.
- **Home & missing-poster polish**: pass `movieFocus(null)` when focusing a `See all` action card so Home keeps the clock/wallpaper instead of showing giant `"See all"` hero text; replace the `ic_apps` placeholder icon on missing-poster media cards with `PosterStateMark(PosterState.Error)`; and add `4 dp` start breathing room to `MatrixMenu` so the sliding left focus rail never kisses focused pill edges.
- **Mali-G52 GPU smoothing**: pre-composite the `LinearGradient` dim once per settled wallpaper bitmap inside `MatrixBackdropState` so settled frames render one full-screen pass instead of two.

## 3.2.11 — stable

- **Seamless full-screen pages & smooth transitions**: omit the outer `MatrixGlass` border on full-screen `wide` panels (`All apps`, `Edit favorites`, `App channels on Home`, `Search`, lists, wallpaper gallery) while keeping the rounded edge rim on floating side-drawer panels; add `matrixHorizontalScrollEdges` fading to Search's `Recent searches` and `Suggested for AI Discovery` chip rows; and refine `MatrixPanel` transitions with `FastOutSlowInEasing` (`260 ms`).
- **Scroll edge fade fix**: restore clipped-strip `DST_IN` + `backdrop.draw()` fading in `matrixScrollEdges` so `All apps`, `Home settings`, and other scrolling views fade cleanly into the exact blurred wallpaper or translucent glass panel instead of painting a solid black gradient bar.
- **Cinema title/backdrop sync & toolbar stability**: keep `HomeHeader`'s Cinema title/logo paired with the published `glassSource.key?.identity` so text never leads a stale backdrop; record `wallpaperTiming.decodeFinished()` for Cinema frames so `lastDecodeEndMs` does not stay at `-1`; and retain the previous `cinema:` `ToolbarWarpFrame` while its replacement renders for the same crop/backend/corner/quickActions to avoid `CPU_WARP` flicker.
- **Cinemeta hero backdrop fallback**: for SIMKL, TMDB, Stremio, and catalog cards without a wide backdrop, resolve widescreen backdrops from Cinemeta/Metahub (using direct IMDb IDs from `MediaLinks.parseTitle` or exact title+year catalog lookup) with a bounded LRU cache including negative hits.
- **Android 14 predictive back opt-in**: enable `android:enableOnBackInvokedCallback="true"` in `AndroidManifest.xml` to silence repeated `WindowOnBackDispatcher` warnings.
- **Focus glow race & STATIC TV GPU smoothing**: replace the shared mutable `RuntimeShader` in `MatrixGlassBorder` with a lazy per-border instance so concurrent focus crossfades never clobber uniforms; gate AGSL `drawGlow` and `Modifier.dropShadow` to `MatrixMaterialQuality.FULL` so `STATIC` GPUs (e.g. Mali-G52 TVs) use the lightweight cached 4-ring stroke glow and avoid extra blur scratch render targets.

## 3.2.10 — stable

- **Live wallpaper accuracy in Liquid Glass**: key `WallpaperHoldCache` by file stamp (`length:lastModified`) alongside path so overwritten or rotated wallpapers never restore a stale cached frame; pair each `HomeFrost` with the exact decoded wallpaper bitmap it was blurred from so toolbar/dock warps can never composite a new background over an old frost; track decoded wallpaper identity and generation across `ON_STOP` holds so changed wallpapers always refresh; snap cross-fade progress back to `1f` when dropping previous frost or exiting a fade; refresh `HomeDockGlass` crop whenever the frost publication updates; and dial stacked dock warp saturation from `1.48×` down to `1.18×` so warm skies stay vibrant without harsh orange banding.
- **Favorites bar return anchor**: when pressing Up from the first channel row back to Favorites, intercept cleanly into `moveToRow(favoritesKey)` and scroll to the full hero top anchor (`offset = 0`) even if the dock is partially visible at the top; always anchor Favorites to `0` when no Now Playing card is active; and attach `AtomicRowBringIntoViewElement` to the Favorites hero box so focus entry never hides the heading or pins the dock under the clock.
- **Smooth focus, scrolling & Search performance**: replace per-frame `saveLayer` + redundant `backdrop.draw` + `DST_IN` masks in `matrixScrollEdges` with cached gradient overlays; convert `matrixFocusScale` to a zero-recomposition `Modifier.Node` using `placeWithLayer`; isolate `MatrixArtwork` focus/glow state inside `ArtworkFocusPair` so `AsyncImage` and badges never recompose on focus moves and cache badge WCAG contrast solves once per theme; reduce API 26–32 focus glow rings from 12 to 4 and debounce rapid D-pad glow sweeps; switch Search and Home Favorites focus tracking to non-recompositing `FocusedCardRef` holders; remove the nested `MatrixBackdropSurface` inside `MatrixAiResultSummary`; move skeleton pulse alpha reads (`MatrixLoadState`, AI suggestion chips) into `graphicsLayer`; shorten `AnimatedContent` exit so the AGSL orb stops overlapping grid inflation; and tune oversized `LazyLayoutCacheWindow` pre-composition budgets across Home and MediaGrid.

## 3.2.9 — stable

- **Search posters and captions**: AI Discovery posters stay at the Card size. The year and the one-line reason under each poster stay inside the search panel, instead of falling below the visible area.

## 3.2.8 — stable

- **Readable What's new**: the update notes screen shows changelog titles in bold and each item as a normal bullet, instead of printing the markdown markers.
- **Search cards and Home start**: a TV-sized Compose UI test showed search titles clipped below the viewport and Movie badges cut to "Mo…". Result cards keep the title, rating, and one-line description fully visible. The AI summary uses panel glass and one line until expanded. While Home is still loading, Edit favorites stays hidden and focus stays on Inputs, then moves to the first favorite when the list arrives.
- **Home motion**: Home keeps the next channel composed so Down does not build that row during the move.
- **List pin button**: a pinned SIMKL list showed two checks, one from the selected button and one inside the "On Home ✓" label. The label is now "On Home", and the selected button keeps its single check.
- **Home Down from See all**: a TV-sized UI test showed See all shorter than the poster beside it, so Down focused that previous card. Home row cards now keep the same caption height, and Down moves to the next row.

## 3.2.7 — stable

- **Uniform media cards**: Search, AI Discovery, combined source search, and lists use the Card size setting for column count and poster width. Each card is as wide as its poster, with a two-line title, one-line year and rating, and one-line description. Long text ends in an ellipsis, and missing lines keep their height so rows stay aligned.
- **All sources**: when more than one title catalog is enabled, Search opens on All and merges Catalog, SIMKL, and TMDB into one poster grid. The richer poster, rating, and overview win when the same title appears twice.
- **AI summary on the page**: the discovery summary stays under the result count, shows two lines, and expands in place with OK. The separate Read summary button is gone.
- **Catalog posters**: a Cinemeta title with no poster URL uses the Metahub poster for its IMDb id. AI cards badge Movie or Series like the other sources.

## 3.2.6 — stable

- **Larger AI Discovery posters**: keep explanation-grid posters at the shared portrait width for the columns on screen, grow them up to the size ceiling when the grid is tall enough, and make each card the same width as its image so titles and reasons no longer sit in a wider empty column. A short Search or list viewport no longer shrinks portrait posters below the Card size setting.

## 3.2.5 — stable

- **Faster, settled Home glass**: snapshot the Favorites dock crop when Home scrolling stops so the dock lens and contrast no longer stay on the pre-scroll wallpaper; retry a transient AGSL/CPU warp miss while the same request is current; keep chrome-tone and FocusLight Compose slots stable when frost, dialogs, or reduced motion change; drive Quick Action lens X/Y and FocusLight from the shared `MatrixFocusMotion` spring; keep the lens visible through wallpaper crossfades; and mark cinematic artwork opaque so Home skips the extra gradient overdraw.
- **Smoother, in-sync motion**: let a fresh Home Up/Down press retarget an in-flight row animation; animate the favorites/header anchor instead of snapping after the row move; restore Inputs focus after the async list load; keep the Settings focus marker under reduced motion; size Search installed-app cards from the shared column width; reserve See all caption height on grids; snap Now Playing artwork lift with the same focus target as other cards; honor reduced motion on search-orb status and energy; and apply search progress in callback order.
- **Search progress matches Liquid Glass**: the Search and AI Discovery progress title and live activity panel now use the same panel glass fill, hairline Fresnel rim, and TV Material 3 type as the rest of the launcher, while the streaming step list still updates during search.
- **Home wallpaper stays visible**: keep the last decoded wallpaper when Home stops, and restore the saved hold frame on cold start, so opening the launcher or pressing Home no longer flashes black for several seconds while the wallpaper decodes again.
- **AI, streaming, and launcher reliability**: require exact cleaned-title matches for catalog and metadata identity so sequels cannot inherit a parent film; keep a supplied IMDb id across a transient metadata miss and use the Metahub poster on unresolved `tt` cards; ignore repeated SSE tool-call names; fall back to Gemini thought text when a stream has no visible text; check cancellation on every SSE line; skip update-check UI writes after dispose; catch Home-control start failures and clear pending Home callbacks on unbind; and finish the AOT package broadcast before the speed compile returns.

## 3.2.4 — stable

- **Consistent navigation & focus animations**: animate `MatrixPanel` slide+fade transitions (`220ms`) across Home entrances, depth changes, and same-depth switches; let `MenuMarker` glide on both `STATIC` and `FULL` TVs; enable smooth vertical `animateScrollToItem` row movement on `STATIC` and `FULL` TVs; sync `QuickActionLens` and `FocusLight` to the same damped spring; apply `matrixFocusScale` to `menuRow` buttons and `MatrixTextEntry` (with reduced-motion support); align `NowPlayingCard` artwork lift to shared `MatrixLayout`/`MatrixFocusMotion` tokens; add `animateItem` placement springs and `menuRow` styling to `MatrixOrderScreen`; wrap `MatrixSearchScreen` panes in `AnimatedContent` fades; and add subtle pulsing skeleton loading bars in `MatrixLoadState` and AI suggestion chips.
- **Uniform cards, grids & surfaces across screens**: align `MatrixButton`, `MatrixLoadState`, and the search activity ticker to `MatrixCardDefaults.artworkShape`; scale `MatrixMiniArtwork` corners from `MatrixLayout.cardCorner`; remove duplicate fill+border on `"See all"` cards to match `MatrixActionCard`; unify non-Home caption padding to `MatrixLayout.posterCaptionHorizontalPadding`/`posterCaptionVerticalPadding`; add `reserveMetaLine` and `compactCaption` to `MatrixMediaCard` (with configurable line count on `FocusAwareMediaTitle`) so metadata grids align evenly while wallpaper captions stay compact; standardize `MatrixMediaGrid` padding (`12.dp`) and derive its placeholder `ArtworkPalette` locally from the active theme; and size Search's Installed apps row from `MatrixLayout.cardWidth` / `HomeCardSizing.APP_COLUMNS` and `MatrixLayout.gap`.

## 3.2.3 — stable

- **Gemini 4-Color Flowing Aurora Ribbon**: replace the tight circular glass-marble orb in AI Discovery & Search with a wide, borderless flowing aurora ribbon (`360dp × 116dp` for AI Discovery, `240dp × 78dp` for standard search) powered by a premultiplied-alpha AGSL `RuntimeShader` on API 33+ and a hoisted-`Path` `BlendMode.Screen` Canvas fallback on API 26–32. Uses Google's 2025/2026 Gemini spark palette (`#3186FF`, `#BD99FE`, `#FC413D`, `#FFE432`, `#00B95C`) with screen-like hue-preserving blending and aligns the stage's pill rim, active progress bar, and live ticker dot to match; non-AI catalog search uses the calmer blue–periwinkle–lilac stops. Respects reduced motion.
- **SIMKL custom lists reliability & clear error reporting**: fix `SimklClient.list()` so a failing `/lists/user/{id}` index never blocks loading a pinned or ID-added list; validate cached numeric `user_id` before fetching lists; raise the index request to `limit=500` with a 24h refresh cap (since followed/collaborated lists do not bump `/sync/activities`); clear `lists_stamp` on explicit Refresh; add a **Refresh lists** button and safe malformed-entry skipping in Settings; and surface exact reasons (such as `premium_only` / PRO-or-VIP required, `oauth2_token_required`, `private_list`, quota limits, or random-order auto lists) across Home, Browse/Pin, Test Connection, and List view.

## 3.2.2 — stable

- **True Liquid Glass Siri AI Orb (AGSL + Silk Ribbon Fallback)**: rebuild `MatrixLiquidSiriOrb` with a real GPU AGSL `RuntimeShader` on API 33+ (zero readback or `saveLayer`) modeled after iOS 27's dark glass marble — Snell's-law lensing, R/G/B chromatic dispersion, 4 domain-warped volumetric spindle wave ribbons, additive hot-core fusion, curved top-left studio specular crescent, and bottom-right caustic meniscus arc — plus an upgraded clipped `BlendMode.Screen`/`Plus` flowing silk-ribbon fallback for API 26–32. Orb motion subtly intensifies by discovery stage and respects reduced motion.
- **Live streaming activity for AI Discovery, MCP tools & Search**: enable real SSE streaming (`stream: true` for OpenAI-compatible providers and `:streamGenerateContent?alt=sse` for Gemini, with automatic non-streaming fallback) so reasoning progress, tool call requests, and streamed pick counts appear live; restore a sleek translucent Liquid Glass activity ticker under the orb showing real MCP tool starts & completions, web search queries, stream checks, and incremental poster counts for all search sizes (including Catalog, SIMKL, and TMDB).
- **AI Discover poster reliability fixes**: fall back to Cinemeta whenever TMDB or SIMKL matches a title without a poster URL (merging missing posters/ratings/SIMKL refs), retry the alternate media type (`movie` ↔ `series`) on Cinemeta misses, add Tier-5 subtitle matching with ±1 year tolerance, guard against literal `"null"` and cleartext `http://` poster URLs (upgrading to `https://`), and fall back to Stremio's official Metahub CDN for verified `tt` IDs.

## 3.2.1 — stable

- **Liquid Glass Siri Orb for AI Discovery & Search**: replace the boxy top-aligned MCP status card and technical log list with a centered, luminous Liquid Glass v2 orb stage (ambient iridescent halo, dark crystal core, four counter-orbiting silk plasma lobes, bottom-right caustic bounce, concave top-left specular glint, and hairline Fresnel rim) gliding at 60 fps on both `FULL` and `STATIC` TVs.
- **Calm, TV-friendly progress copy**: translate raw tool/MCP messages into concise stages (*Thinking…*, *Checking live details…*, *Searching the web…*, *Curating picks for you…*, *Loading artwork…*) with a sleek 4-dot glass stage indicator and frosted capsule eyebrow pill. Respects reduced motion.

## 3.2.0 — stable

- **Liquid Glass v2**: replace per-channel RGB tone crushing behind Quick Actions with luminance-preserving Rec.709 shoulder roll-off and `1.48×` vibrancy so bright sky wallpapers stay rich and colorful instead of turning gray; blend ambient wallpaper tint into the toolbar base.
- **Hairline Fresnel rims & liquid focus lens**: replace thick opaque white borders with crisp `0.5dp`–`0.75dp` clipped directional Fresnel hairlines across `HomeChrome`, `HomeDockGlass`, `QuickActionLens`, and `MatrixPanel`; switch `QuickActionLens` from `clipPath` to a cached `BitmapShader` with subtle horizontal travel stretch and inner bevel depth; soften focused non-destructive button rings to `1.15dp`.
- **Corner-weighted chromatic dispersion & meniscus curvature**: add circular meniscus edge curvature, subtle edge-only prismatic R/G/B dispersion, and inner bevel shading to the API 33+ AGSL shader (1 tap in the flat center, straight edges stay clean); let `HomeDockGlass` use AGSL on qualified API 33+ GPUs when settled.
- **Vibrancy across all tiers & liquid focus motion**: apply a gentle `1.22×` Rec.709 vibrancy boost inside `wallpaperBlur` (benefiting API 26–30, Now Playing, and fallback frost), tighten `FocusLight` into a softly damped spring specular rim sweep, and add a subtle `1.035×` 2-layer focus lift on Now Playing artwork.
- **CI & dependency updates**: upgrade and SHA-pin all GitHub Actions (`actions/checkout@v7.0.1`, `actions/setup-java@v6.3.0`, `android-actions/setup-android@v4.0.4`, `gradle/actions/setup-gradle@v6.5.0`, `actions/upload-artifact@v7.0.2`) to resolve deprecation warnings and harden release security; update `androidx.exifinterface` (`1.4.2`), `com.google.zxing:core` (`3.5.4`), and `org.json:json` (`20260814`).
- Document Liquid Glass optical tokens and tier rules in `DESIGN.md` and add regression coverage for sky-blue chroma preservation.

## 3.1.0 — stable

- **Reliability & safety**: fix update-check cancellation so disposing never overwrites state or deletes a cached verified APK, route AI IMDb cross-references through `SimklClient.lookupImdbId` without holding `simklGate`, harden AI and WebSearch HTTP connections against unexpected schemes and redirects, add `HomeFeedSource` fetch timeouts, synchronize `GuardKeep` receiver registration, standardize `RECEIVER_NOT_EXPORTED`, harden `AotOptimizationManager` and `UpdateInstallResultReceiver`, clean up `InputKeyService`/`HomeKeyService` on unbind, and propagate `CancellationException` cleanly across async calls.
- **TV performance & stability**: pause `HomeDockGlass` tone and CPU warp while scrolling, remove `BoxWithConstraints` subcomposition from media cards, reuse a shared AGSL glow shader across focused cards, drop redundant `graphicsLayer` allocations, optimize `wallpaperBlur` vertical pass to row-major cache-friendly accumulators, size Coil previews with `RGB_565`, cap `rememberSaveable` search cards, move `themeFile.exists()` and voice-availability checks off the main thread, and guard focus requests safely across lazy lists and dialogs.
- **Build, CI & APK size**: run `:app:lintRelease` and keyless `:app:assembleRelease` in CI, strip 84 unused AndroidX locale tables (`localeFilters += ['en']`), exclude duplicate `META-INF/androidx/**` license files, align `lifecycle-runtime-compose` to `2.10.0`, validate `versionCode`, remove the invalid `gradle.properties` flag, and add cleanup regression tests.
- **Cleanup & docs**: remove dead code (`MatrixTheme.contrastRatio`, unused `MatrixLayout` fade constants, unused `MatrixPrefs.ROTATION_MINUTES_DEFAULT`), deduplicate SHA-256 hex formatting, unify `SimklClient.DEFAULT_SECTIONS` and `MatrixPrefs.FILE` references, prune local backups past `MAX_FILES` on save, reconcile screenshot rules, fix `docs/CLEANUP.md` links, and require `TV_SERIAL` in `tools/adb_tv.ps1`.

## 3.0.5 — stable

- Exit Ambient Mode / screensaver before opening Matrix Home when the remote's Home button is pressed while wallpaper is showing, so Home lands directly on the launcher instead of staying behind the screensaver.

## 3.0.4 — stable

- Keep Matrix Home control working after TV standby and background process stops when Startup recovery is enabled: `HomeRecovery` now listens for Suspend-to-RAM wake and interactive screen-on events, restores the master Accessibility switch, and rebinds a still-selected but disconnected service without altering other services or an explicit opt-out.
- Settings → Home & remote refreshes live on return from Android Accessibility, clearly distinguishes *Active*, *Paused by TV*, and *Selected, not running* states, offers a direct **Repair Home control** action when permitted, and documents TV Auto-start setup alongside `WRITE_SECURE_SETTINGS`.
- Matrix Home surfaces a single non-blocking notice on startup if Home control remains selected in Accessibility yet stopped by the TV.

## 3.0.3 — stable

- Search keeps one focus target for each result set and avoids repeatedly scanning cards as you browse.
- Search, media lists and saved wallpapers skip unnecessary scrolling when the target card is fully visible.
- Saved wallpapers reuse the current selection for both display and focus.

## 3.0.2 — stable

- The selected Quick Action magnifies the toolbar under its icon. The focus lens moves with your remote and respects reduced motion.
- Quick Actions uses lighter glass with local highlight control and contrast checks for white labels. Favorites keeps its existing glass.

- AI Search keeps each summary with its own results, including cached pages. Matching installed apps remain accessible when an online lookup fails.
- Returning to a visible app or Settings option avoids an unnecessary scroll. Home draws focus reflections separately and respects reduced motion.
- Reduced offscreen work during poster lookup and shortened decorative card animation on constrained TVs.
- This update preserves your launcher settings and package identity. Some TVs may still drop frames during navigation.

## 2.7.38 — stable

- Settings opens without an extra panel slide. Menu rows stay at their normal size. TVs with full animation support move the shared focus marker in its own layer.
- Cinematic Home retains the current artwork behind panels and skips reloading it when you return to the same title.
- Home prepares fewer offscreen rows and waits for scrolling to settle before warming one upcoming poster from cache.
- Some TVs may still drop frames during navigation.

## 2.7.36 — stable

- Home blends wallpaper and movie artwork during transitions. The toolbar and Favorites dock use softer glass with highlights that follow remote focus.
- Slowed the color sweep around focused cards and added short transitions between panel pages when motion is enabled.
- Known issue: navigation can still stutter, especially in Settings. We observed this on a TCL Android TV during preview testing.

## 2.7.35 — stable

- Search focuses movies first. Installed apps scroll with mixed results and remain directly accessible for app-only searches.
- Fit artwork to the available grid height, simplify Settings and Search, and add a moving highlight to focused cards on supported TVs.

## 2.7.34 — stable

- Browse with a clearer Home toolbar, transparent resting controls, light labels and a curved reflective rim. Wallpaper detail stays visible under the glass.
- Includes Cinematic Home from 2.7.33. Enable it in Wallpapers to see channel artwork, logos and playback progress as you browse.

## 2.7.33 — stable

- Turn on Cinematic Home in Wallpapers to see focused titles, channel-provided artwork, descriptions, ratings and progress. The clock and saved wallpaper remain the default.
- Give glass panels clearer wallpaper detail on Android 13 and newer, with stronger toolbar edge refraction and cached frost on older TVs.

## 2.7.32 — stable

- Keep the first playable channel ready when moving between Favorites and that channel, reducing repeated layout work. Release it when focus moves deeper or Home is covered.

## 2.7.31 — stable

- Reduce unnecessary Home work as D-pad focus moves between rows.
- Keep upcoming rows and cards prepared while retaining fewer items behind the scroll direction.
- Skip scroll-edge rendering setup when neither edge needs a fade.

## 2.7.30 — stable

- Skip drawing hidden backdrop layers when an opaque wallpaper fills Home.
- Keep SIMKL pagination reachable when a page contains no playable titles.
- Show recommended AI models and a retry action when the live model list fails.

## 2.7.29 — stable

- Browse older and newer local backups from TV settings, including backups beyond the 32 most recent.
- Load each enabled SIMKL library once per Home refresh and reuse it across status rows.
- Start wallpaper lookup earlier and check the selected file in the same background operation. Add wallpaper startup timings to TV diagnostics.

## 2.7.28 — stable

- Show local Home content before optional SIMKL sync finishes on startup. Fetch later SIMKL search pages and honor server retry delays.
- Reduce full wallpaper reads and keep import decoding outside the wallpaper collection lock.
- Open installed apps without resolving packages on the UI thread. Use playback callbacks to reduce repeated Android media-session reads.
- Reuse verified updater downloads and clear stale files while protecting the pending install.
- Limit GPU probes to one at a time and respect Matrix safe mode in Quick Settings. Startup recovery repairs the accessibility master switch without changing which helpers are selected.
- If firmware leaves Home control selected but unbound after an update, re-enable it in Android Accessibility.
- Stop canceled AI discovery from starting another provider request, and distinguish catalog matches from verified streaming availability.

## 2.7.27 — stable

- Home returns to the first Favorite even from a channel, settings dialog, or another app. Removed the second channel scroll correction that competed with Compose focus reveal.
- Replaced visibly banded Android 12 focus halos with a softer outward falloff, shared the artwork rim/halo animation, and shortened the qualified-device focus sweep to one settling cycle.
- Kept cached Liquid Glass refraction available on Android 13+ when GPU qualification is unavailable, with existing frost, solid, low-memory and reduced-motion fallbacks preserved.
- Commons downloads search up to three batches for new landscapes, prevent concurrent refreshes, preserve the selected wallpaper, and avoid deleting another active download's temporary files.
- Updated the stable Compose BOM to `2026.12.00`.

## 2.7.26 — stable

- **Apple TV hero layout & row-scoped scroll framing**: Added open hero wallpaper breathing space between the top header/toolbar and the Favorites dock so wallpapers show clearly on landing without slicing the first channel row in half; added atomic `[heading + cards]` bring-into-view bounds and top-aligned row scrolling so navigating down cleanly clears Favorites instead of leaving it half-clipped under the clock.
- **Android 12+ Liquid Glass & GPU qualification**: Fixed `MatrixGpuQualification` / `MatrixGpuEvidence` thresholds and probe triggers (decoupled 60 Hz budgets, bounded off-main probe without screen-off hibernation lockouts, `THERMAL_STATUS_LIGHT` support, consecutive bad-frame revocation), upgraded `MatrixWallpaperFrost` to 2-pass blur with zero extra allocations (removing dead `sharpBounds` scanning), fixed per-recomposition chrome tone resets so `CPU_WARP` / `AGSL_WARP` stay engaged, added ambient-blended glass tints, full-perimeter specular rims, translucent `MatrixPanel` with native cross-window blur passthrough, and API 31+ `QuickSettingsActivity` blur.
- **SIMKL lists, "See all", cards, Search & cleanup**: Fixed `tvCardClickable` click lockout after long-press dialogs, rendered `"See all"` cards as Liquid Glass action tiles (`ic_matrix_list`, no hold-to-reorder), forwarded SIMKL metadata/ratings/mixed-list types and added 4-pin cap enforcement + Retry / Previous page controls, fixed badge overlap and Search badge truncation, fixed `MatrixOrderScreen` D-pad moving trap, fixed Search voice timeout/permission handling, `MatrixTextEntry` focus/maxLength/`Down` behavior, page-by-page Search pagination, AI/Ollama/Gemini/DuckDuckGo issues, App Grid favorite syncing, breadcrumbs, Compose 1.13 deprecations, and removed leftover `DIAG-BUG2` scaffolding and unused resources.

## 2.7.25 — stable

- Removed rectangular dark text backings across Home clock, row headings, and card titles: replaced feathered box shaders with crisp shadow-backed typography and focused card title highlighting so bright wallpapers stay free of uneven dark blocks.
- Eliminated multi-second black wallpaper delays on TV cold start: recovered quickly from transient startup `TRIM_MEMORY_RUNNING_CRITICAL` events when `ActivityManager.MemoryInfo.lowMemory` is false with exponential thrash-safe backoff instead of sleeping 10 seconds, resolved the cached wallpaper path eagerly in `onCreate`, published the decoded bitmap before blur/grid generation completes, fast-pathed unexpired `PersonalWallpapers.current()` lookups without directory scans, checked cancellation once per blur scanline, and stopped holding the wallpaper lock across Commons network refreshes.

## 2.7.24 — stable

- Fixed Liquid Glass qualification and memory recovery on Android 12 and Android 14 TVs: removed the 1080p display cap on GPU probes so 4K Android 14 panels qualify, restored wallpaper work cleanly after memory trim or pressure, accepted `USAGE_GPU_COLOR_OUTPUT` and `DATASPACE_UNKNOWN` during AGSL toolbar readback, and skipped cross-window blur listener registration below `FULL` tier.
- Fixed clipped poster caption boxes and ambient-mode dark halo patches: inset poster caption feathering inside card boundaries, bounded ambient artwork text contrast to the active palette, kept portrait poster artwork at 70% or more of preferred height, and improved dark glass drawer rim contrast.
- Upgraded to Gradle 9.5.0, AGP 9.3.3, compileSdk 37.1, and Compose BOM `2026.11.01` (Compose `1.13.0`), adopting native `DialogProperties` window blur with `LocalWindowInfo.isCrossWindowBlurEnabled`, `computedStateOf`, `LineHeightStyle.Mode.PerLine`, state-based text fields, and `CacheWindow` list APIs with zero compiler or lint warnings.
- Isolated D-pad focus recomposition on Home Favorites and media cards and halved API 31/32 focus glow stroke overdraw.

## 2.7.23 — stable

- Fixed the toolbar lens stalling on Android 13 and newer: the readback now polls the graphics fence with zero-duration waits against its deadline, so a fence that never signals can no longer strand the lens for hours. The TV (Android 12, CPU lens) was never affected.
- Home text backings are now feathered strips sized to the text — clock, headings, poster captions — instead of flat square slabs over the whole row.
- The CPU lens now engages on Android 12/12L, so the toolbar lens actually paints on the TCL.
- Favorites dock tint is stronger over bright wallpaper, toolbar labels stay visible in every focus state, and progress bars are thicker with a visible minimum mark.
- AI Discovery summaries are capped at one-third of the results height; the full summary opens in a dialog capped at 85% of the screen or 720 dp, and pressing Down at the end of it closes the dialog and returns focus to Read.
- Media-type badges outside Home now use the opaque pill, so they stay readable over bright posters.

## 2.7.22 — stable

- Home toolbar now refracts the held wallpaper instead of sitting on flat frost or solid chrome: Android 12/12L uses a CPU lens, Android 13 and newer uses an AGSL lens, with contrast re-solved on the warped pixels so toolbar text stays readable on any wallpaper.
- If the lens is unavailable or the backdrop is unverified, the toolbar falls back to verified frost, then solid chrome; scrolling stays solid and inactive Home stays on verified frost.
- Favorites dock and Now Playing keep their cached frost treatment, unchanged.
- Panels now use the same base gradient as other surfaces plus the panel material — their distinct dark frosted texture is gone, so check panels on the TV.
- Glass code is split into small modules (frost capture, warp, contrast, tiers/probe, theme roles); dead code removed (unused decode helper, unreachable panel texture branch).

## 2.7.21 — stable

- Home text is now readable on any wallpaper: the contrast solver keeps the darkest and brightest value in each wallpaper cell, so a bright stripe behind a letter can no longer slip through, and text falls back to a safe colour while scrolling or before it is solved.
- Toolbar and Now Playing chrome solve contrast from the actual frost pixels with guards for filtering and dim rounding; the toolbar now uses solid chrome while scrolling, like Now Playing already did.
- Imported themes are resolved against the real surfaces they are drawn on: a transparent white becomes solid white instead of invisible, Edit Favorites and focused buttons stay readable on any imported surface or accent, and theme edits in Settings apply the same resolved colours live as after a reload.
- Wallpaper decoding is bounded before allocation: a source-aware sample size caps the native decode for large legacy wallpapers, and the palette is derived from the bounded bitmap.
- Memory trims park the wallpaper work instead of restarting it: the work is cancelled, references are dropped, and the wallpaper returns on stop/resume.
- Notes: live blur is removed on Android 13 and newer — the tray and Now Playing now use solid chrome there, since the live-blur contrast envelope could not be verified; Android 12 (API 31) is unaffected and keeps cached frost, and the dock and Now Playing still use cached frost. Dialog blur is unchanged.

## 2.7.20 — stable

- Home header is now a compact toolbar tray instead of a full-width dark slab: the clock sits over the wallpaper with a local fade, and the Favorites dock is a light decorative wash, so the wallpaper shows through.
- D-pad Down now moves from the toolbar straight to the Favorites row, and Up returns to the last toolbar tool; the list viewport starts below the measured header, so rows no longer slide under it.
- Live blur on API 31 is replaced with cached frost for the tray (live blur stays on qualified Android 12L and newer), and the Home dim is lighter.

## 2.7.19 — stable

- Header frost now clipped to its own surface: the floating header's blur no longer paints over the Home rows below it, fixing Home content hidden under the blur on an API 31 cold start.
- Local backups are findable and survivable: new "Copy latest backup to Downloads" (picker-free, survives uninstall), newest-first listing across both backup locations, failure reasons shown on save, and an uninstall warning on the save action.
- Updater settle path hardened: the install session is saved when opened, settled before abandoning, and result handling stays off the broadcast thread.
- Theme import now applies the imported state directly.

## 2.7.18 — stable

- API 31/32 live blur: FULL live blur now enables on Android 12/12L — GPU qualification no longer needs the API 33 fence; on 31/32 the probe waits on the image planes instead, on a dedicated thread.
- Notes: API 31 is provisional (Haze recapture cost on 31 is unmeasured); older TVs (likely API 30 and below) still use static frost.
- Tests: 361 JVM tests, all passing; lint 0 errors.

## 2.7.17 — stable

- Liquid glass Phase 1: whole-launcher iOS-style liquid glass with live backdrop blur — the floating header blurs scrolling posters (Haze 2.1.0), glass tokens with WCAG contrast gates, wallpaper-tinted frost, focus springs, and dialog blur-behind with an always-present fallback.
- Toolchain migration: AGP 9.1.1, Gradle 9.3.1, compileSdk 37, Kotlin 2.4.21; targetSdk 34 and minSdk 26 unchanged.
- Notes: live blur needs Android 13+ (API 33); Android 12 and older, and 4K displays, stay on static frost. Now Playing loses its blue outline when unfocused; focus glow preserved.
- Tests: 360 JVM tests, all passing; lint 0 errors.

## 2.7.16 — stable

- TV document fallback: Backup, theme import, and the wallpaper picker no longer crash on TVs with no file-picker app (e.g. old TCL) — document launches are now guarded, so Matrix checks a picker exists first and shows a clear notice instead of failing with "there is no app that can do this".
- Wallpapers: new "Choose image" picker entry, and permission / empty-index / query-failure states are now reported separately with the correct label ("Storage" on Android 12 and older).
- Backup: new "Save on this TV" / "Restore from this TV" actions that need no picker at all, with a note that the file is removed if Matrix is uninstalled.
- Tests: 335 JVM tests, all passing; lint 0 errors.

## 2.7.15 — stable

- Card focus border cleanup: removed the redundant solid white outer `ClassicCard` border (`Border.None`) so focused cards frame cleanly with the artwork's fitted `MatrixGlassBorder` glow rim, focus scale, and highlighted card title.
- Card & grid performance: isolated animated glow and rim passes in `MatrixArtwork` and `NowPlayingCard` via shared `MatrixGlassBorderHolder` leaves so 12 s sweep frames do not redraw artwork, badges, or frost blur; moved focus-palette sampling into the draw phase; cached `PosterStateMark` paths via `drawWithCache`; replaced per-card `Calendar` allocation with `Year.now()`, skipped empty `ImageRequest`s, and added `contentType` / `itemsIndexed` across card grids and lists.
- Tests: 314 JVM tests, all passing; lint 0 errors, 0 warnings.

## 2.7.14 — stable

- Now Playing polish & leak fix: avoid re-extracting and re-scaling media artwork bitmaps on every playback-state tick, avoid a 1×1 initial wallpaper request before backdrop measurement, and decouple `NowPlayingMedia` from `Context`-holding instances.
- Search & service reliability: restore matching AI summary on cached AI searches, guard receiver unregistration in `HomeKeyService`, and use non-deprecated `ACTION_DELETE` in `AppManagement`.
- Cleanup: resolve all compiler and lint warnings (KTX extensions, `onEnter` focus properties, backup nullability, unused string removal) and refresh project documentation.
- Tests: 314 JVM tests, all passing; lint 0 errors, 0 warnings.

## 2.7.13 — stable

- Now Playing card (PR #16): its own glass row at the top of Home, shown only while something is playing or paused — artwork and title plus the channel or app line, with play/pause and skip controls. No progress bar in v1. A show/hide toggle in Settings, on by default. Note: Notification access must be enabled on the TV for the card to appear (Settings → Apps → Special app access → Notification access).
- Tests: 313 JVM tests, all passing; lint 0 errors, 6 warnings.

## 2.7.12 — stable

- Updater settle fix (PR #14): after a 2.7.11 install attempt, the updater no longer fails every retry — it now checks whether the saved install session still exists before clearing it, treats a missing or not-owned session as already settled, and logs the error and session id instead of hiding it.
- Tests: 306 JVM tests, all passing; lint 0 errors, 4 warnings.

## 2.7.11 — stable

- Card-size policy (PR #11): one shared portrait-width calculation for Home, Search and the list page, so both screens now size posters the same way; four distinct poster sizes replace the single 144 dp ceiling (Large 168, Medium 126, Compact 99, Small 81 dp at the 960 dp reference window, scaling with the viewport); the grid uses the theme gap consistently; effective columns now resolve from one runtime-aware safe-mode source.
- Tests: 296 JVM tests, all passing; lint 0 errors, 4 warnings.

## 2.7.10 — stable

- Order-screen fixes (PR #8): pressing OK on a channel row acts at once (the 400 ms first-press ignore is gone); hold-OK to show or hide a channel now uses a timed hold instead of depending on the remote sending key repeats; rows show ✓ shown / ○ hidden; gamepad A saves a move like OK.
- Settings rows no longer show a pale unfocused border (PR #8); the focused border is unchanged.
- Temporary diagnostic for the size-checkmark delay (PR #8): logging only, off by default.
- Tests: 291 JVM tests, all passing; lint 0 errors, 4 warnings.

## 2.7.9 — stable

- Impeccable design setup (PR #6): vendored skill (v4.10.0), Codex design hooks with a `.kt` detector, product context and design tokens in PRODUCT.md / DESIGN.md. Config/setup only; no app code changed.
- Tests: 786 JVM tests, all passing; lint 0 errors, 4 warnings.

## 2.7.8 — stable

- Impeccable P1 fixes (PR #4): AI search now shows a Siri-style orb (56dp luminous sphere, five-colour sweep swirl, one rotation per 6s, gradient confined inside the orb); theme changes apply live without restarting the app; a Cinemeta outage now says "Catalog unavailable — check connection" instead of "no results"; focused cards get a solid 2dp theme ring and a bolder title, and posters have loading and error states.
- Tests: 786 JVM tests, all passing; lint 0 errors, 4 warnings.

## 2.7.7 — stable

- Release pages now show only the APK: the SHA-256 moves into the release notes (`SHA-256: …`) and the updater reads it from there, with the `.sha256` sidecar as fallback for older releases (PR #2).
- Tests: 256 JVM tests, all passing; lint 0 errors, 4 warnings.

## 2.7.6 — stable

- The Nuvio-way updater reads GitHub Releases and checks APK size, SHA-256, package, version and signing certificate.
- The application ID changed to `com.matrix.launcher`. The first build signed with the new bitmere key requires a manual clean installation.
- GitHub Releases now serves the APK and checksum directly and supersedes the historical mirror.

## 2.7.5 — stable

- Cleanup and release gates (PR #14): docs corrected to Actions-only signing with the clean-install warning; CI gains a fail-closed `quality-gate` job; the release workflow is hardened (certificate pin, resumable publish, ephemeral signing material, anonymous verification); `tools/release_gate.py` validated the release and mirror before publishing.
- First release signed with the rotated key: this will NOT install over the TV's launcher — uninstall the old build and reinstall, then updates work normally.
- Tests: 260 JVM tests, all passing; lint 0 errors, 3 warnings.

## 2.7.4 — stable

- Update flow fixes (PR #13): release notes now open in a dedicated reader screen with Up/Down scrolling; installs now ask for confirmation (Update/Cancel) on API 31+ instead of installing silently; the launcher reopens itself after a successful install.
- Tests: 260 JVM tests, all passing; lint 0 errors, 2 warnings.

## 2.7.3 — stable

- Mirror filenames (PR #12): the release workflow wrote the APK with the v-prefixed name (Matrix-Launcher-v<version>.apk) in the filename and in latest.json, matching the earlier mirror files.
- Tests: 258 JVM tests, all passing; lint 0 errors, 3 warnings.

## 2.7.2 — stable

- Mirror automation (PR #11): the release workflow published the APK and latest.json to the public release mirror automatically, so in-app update checks could see new versions without a manual step.
- Repository docs organized: TODO and llms-full moved into docs/, CLEANUP and PROVENANCE moved into docs/, with new documentation and tool indexes.
- Tests: 258 JVM tests, all passing; lint 0 errors, 3 warnings.

## 2.7.1 — stable

- Audit fixes (PR #10): all 31 findings from the full-code audit of 2.7.0 addressed. Backups are now strictly validated against a key schema with exact types and value bounds, and the TMDB key is never exported or imported; AI and TMDB key fields are masked by default with an eye icon to reveal; the update installer is session-correlated with resolved settings fallbacks and safe retries; SIMKL add-by-ID no longer navigates away immediately; AI tool calls and response reads are bounded; non-Latin titles no longer collapse and media matching respects the media kind; the per-channel cap no longer discards better late candidates; the structure-audit tool is fixed.
- Tests: 258 JVM tests, all passing; lint 0 errors, 3 warnings (two deliberate `commit()` uses for failure detection, one Gradle-version notice).

## 2.7.0 — stable

- Manual update check: the About page now has a "Check for updates" row. It checked the public release mirror for a newer version, downloaded the APK with progress, verified its SHA-256 before installing, and installed it — silently on Android 12+ once the running build has the updater; the first update from an older build shows the system confirmation screen instead.
- Tests: 231 JVM tests, all passing; lint 0 errors, 0 warnings.

## 2.6.0 — stable

- Release pipeline: CI now runs the `:core` tests too, so a green run proves the whole suite; the release workflow's header no longer claims releases are debug-signed — they are signed with the permanent release key.
- Everything since 2.5.4 in one version: the test cleanup and slow-test fix (PR #5, #6), lint clean, and the small-wins bundle — capability-gated effects for old and new TVs, artwork hardening, and bounded channel, label and top-metas lookups (PR #7).
- Tests: 212 JVM tests, all passing; lint 0 errors, 0 warnings.

## 2.5.4 — stable

- Focus glow: the focused card's glass rim now revolves for 12 seconds when focus lands, then holds still — long enough to actually see it glow. Home still draws 0 frames at rest.
- Theme page: the ten token rows are now tappable — tap Focus zoom, Tile size, Corner radius, Gap, or any colour to cycle its value. The new value is saved to theme.json and applied straight away. All rows are reachable by D-pad now.
- Search posters: AI search no longer makes a second Cinemeta details fetch when only the IMDb rating is missing, so posters resolve faster.

## 2.5.3 — stable

- Performance refresh: removed the dead Cinemeta catalog fetch; AI search now dedupes repeated titles and memoizes lookups within one search; Home load no longer queues behind SIMKL work (separate locks); SIMKL feed sections load in parallel; web-search cache is bounded and DuckDuckGo + Wikipedia are fetched together; hot-path regexes are compiled once.
- Search refresh: a Refresh button in the search header forces fresh results, bypassing the 10-minute cache for that query (including AI search).
- AOT status rows are now plain text (title + fully wrapped subheader), after the info-card layout truncated the detail.
- Focus glow: the focused card's glass rim sweeps once when focus lands, then holds still — Home draws 0 frames at rest. The highlight (focus outline, 1.5% scale, backdrop change) is unchanged.
- Theme tokens: a theme.json file in the app's files dir + a Theme settings page (10 tokens, validated, contrast-checked).
- Settings backup export/import (Storage Access Framework); secrets are never exported or imported.
- Safe mode: after 3 crashes, or via the intent extra / settings toggle — SIMKL, AI and wallpaper off, default columns.
- Bench harness: tools/bench.py measures cold start, D-pad tour, idle frames, memory and key latency over adb.
- Tests: 212 JVM tests, all passing.

## 2.5.2 — stable

- Settings cleanup: all settings keys now live in one typed `MatrixPrefs` (same values, same `personal_home` file); AI API keys show only the last 4 characters; AOT status rows are info cards, not tappable tiles; settings apply instantly through a `StateFlow` snapshot instead of the preference-revision workaround.
- Code split for maintainability: the 1,366-line search screen and 948-line AI client are split by feature; settings pages live in a registry; 156 settings strings moved to resources (English).
- Permanent release signing: releases are now signed with one kept release key instead of a per-machine debug key, so future updates install cleanly without uninstalling first.

## 2.5.0 — stable

- D-pad Card Navigation & Row Focus Memory: Fixed card focus resetting to card 0 when navigating between rows. Moving Card 1 -> Card 2, down to lower rows, and back up preserves Card 2 focus cleanly.
- Direct Row-Entry Routing: In `MatrixFocusRow`, `focusProperties.enter` cleanly routes to the row's remembered `fallback` focus requester instead of falling back to default or Euclidean bounds.
- D-pad Boundary Safety: Added edge direction cancellation for header (`FocusDirection.Up`) and bottom channels (`FocusDirection.Down`) preventing focus traps or escaping offscreen.
- LazyLayout Pre-caching: Configured `LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 1f)` in horizontal rows so retained and nearby cards stay composed; removed fragile `retainedVisible` layoutInfo check.
- Halved Backdrop GPU Memory (-50%): Converted `MatrixBackdrop` texture generation from `RGBA_F16` to `ARGB_8888` with dithering, reducing GPU memory and texture bandwidth spikes.
- Banner Artwork & Coil Optimization: `HomeArtwork` now renders proportional banners in `RGB_565` (259KB each) with expanded 8MB in-memory cache; disabled crossfades on media cards for smooth 60fps scrolling on TV hardware.
- Fully verified on physical TCL Android TV with UI Automator/dumpsys dumps and zero screenshots.
- [Release notes](docs/archive/RELEASE-2.5.md).

## 2.3.1 — stable

- Siri 3D Glowing Orb: hardware-accelerated animated glass sphere with counter-rotating fluid ribbons (magenta, electric cyan, mint) and additive incandescent white core (`BlendMode.Screen`) matching official Apple Siri aesthetics.
- Real-time AI Reasoning & Activity Stream: transparent chronological stream of live operations (`✓ Analyzing prompt`, `✓ Executed MCP web_search`, `✓ Live facts grounded`, `▶ Resolving official 4K posters & Cinemeta metadata`) replacing static/generic loading placeholders and removing placeholder cards.
- Dynamic AI Discovery Suggestions: real-time trending titles and topics queried from Cinemeta top catalog and web search engine without hardcoded lists.
- In-process Model Context Protocol (MCP) tool engine (`MatrixMcpEngine`): live `web_search`, `tv_context`, and `lookup_stream_availability` tools dynamically invoked by AI models to formulate queries, query installed TV streaming apps, and verify Cinemeta stream availability.
- Multi-turn MCP agentic loop: supports iterative search turns across OpenAI-compatible providers, Neuralwatt, and Google Gemini with native function calling.
- Dynamic temporal anchoring: models receive real-time calendar context (e.g. November 2026) to enforce strict 2025/2026 recency constraints for "latest/recent" queries.
- Clean card metadata: removed redundant `"AI Pick · "` prefix on discovery cards to eliminate text ellipsis on TV displays (`2026 · SIMKL 8.9`).
- Search experience & animations: dynamic animated progress container with stage badges (MCP Grounding, AI Reasoning, Artwork Resolution), animated text transitions, and shimmering 5-column poster card skeletons while searching.
- Animated results reveal: smooth fade/slide-in transition with total results header (`12 titles found · Google Gemini`).
- Recent searches & quick suggestions: persistent search history with "Clear all" button, one-click D-pad chips, and AI suggested query prompts.
- Robust Gemini function calling: supports arbitrary part indices for `functionCall` and full tool schema parity.
- [Release notes](docs/archive/RELEASE-2.3.md).

## 2.3.0 — stable

- Built-in In-App Web Search & MCP Tool Engine (`MatrixWebSearchEngine`): free live DuckDuckGo HTML & Wikipedia search directly from the TV without paid search API subscriptions.
- Direct Google Gemini Provider integration: native `generativelanguage.googleapis.com` support for `gemini-2.5-flash`, `gemini-2.5-pro`, and `gemini-2.0-flash` with structured JSON mode and connection testing.
- Neuralwatt live web grounding: seamlessly feeds real-time 2025/2026 web facts into Neuralwatt `deepseek-v4.1-flash` for 100% free live web recommendations.
- [Release notes](docs/archive/RELEASE-2.3.md).

## 2.2.0 — stable

- Fix D-pad long-press execution on remote key release: capture-phase key interception isolates options dialogs.
- AI Search upgrades: dual-source IMDb ratings on discovery cards, 2-line recommendation reasons, expanded 10–14 title results with 4096 tokens.
- Multi-provider AI search support: OpenRouter live web search plugin, Perplexity Agent API (`/v1/responses`), and per-provider API key persistence.
- Voice recognition enhancements with glowing mic indicator.
- [Release notes](docs/archive/RELEASE-2.2.md).

## 2.1.0 — stable

- Manual reload progress/completion feedback, with retained Settings result and no stale queued notice.
- Shared Home row/header horizontal boundaries and correct Edit Favorites focus bookkeeping.
- [Release notes](docs/archive/RELEASE-2.1.md).

## 2.0.0 — stable

- Artwork-coloured outward Home glow, clear translucent controls and dock.
- Readable settings explanations and fewer unnecessary control allocations.
- Slim translucent Continue Watching progress with watched-percentage accessibility state.
- Shared dynamic row/grid geometry retained; current docs cleaned and historical evidence archived.
- [Release scope and limits](docs/archive/RELEASE-2.0.md), [validation](docs/VALIDATION.md).

## 1.3.0 — stable maintenance

- Fix hidden-result/empty-gallery focus, reuse derived lists and stop cancelled image copies.
- Clarify wallpaper breadcrumbs and remove obsolete native-picker query.
- [Review scope, tests and limitations](docs/archive/RELEASE-1.3.md).

## 1.2.0 — stable

- Finalize the tested beta 1–7 changes: remote-friendly wallpaper browsing/import/share and saved selection, configurable media targets, consistent controls and upgrade-safe Matrix namespace.
- Refresh current documentation and retain earlier validation as history. No new feature or Home-mode changes beyond beta 7. [Release notes](docs/archive/RELEASE-1.2.md).

[Earlier prerelease history](docs/archive/CHANGELOG-THROUGH-1.1.1-BETA7.md).
