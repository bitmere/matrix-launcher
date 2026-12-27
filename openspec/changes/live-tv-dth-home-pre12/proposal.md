# Live TV DTH UX, Richer Telugu/HD Sources, Home Rows & Pre-Android 12 Liquid Glass

## Why
1. On Live TV (`IptvScreen`), the floating `↑ Filters` pill was placed in a `Box` overlay after the grid, so D-pad focus couldn't reach it until scrolling to the bottom; the left sidebar mixed Sources, Filters, and Categories in one vertical list so pressing Left from a scrolled grid landed mid-list. Player hints used cryptic jargon (`"zap"`, `"Audio/CC"`, arrow symbols).
2. Users want richer legal HTTPS Telugu & Indian HD/FAST channel coverage (`in_pishow`, `in_doordarshan`, `roku_all`, `tubi_all` + `tubi_epg`).
3. Users want Live TV channels directly as rows on Home, clearer diagnostics for why Google TV / YouTube TV listings aren't shared via `READ_TV_LISTINGS`, and working Liquid Glass lens refraction below Android 12 (API 26–30).

## What Changes
- **Pre-Android 12 Liquid Glass (`MatrixSurfacePolicy.kt`, `MatrixBackdrop.kt`, `MatrixDialogBlur.kt`):**
  - Unlock pure-CPU `ToolbarWarpBackend.CPU` for API 26+ (removing the unnecessary `sdkInt >= 31` gate) while keeping `CHEAP`/Safe mode safeguards.
  - Ensure `MatrixPanel` uses the held frosted wallpaper backdrop whenever cross-window blur is unavailable (API 26–30 or unqualified GPUs).
- **Richer Telugu & HD Sources (`IptvPlaylist.java`, `IptvEpg.java`):**
  - Add 4 verified HTTP-200 HTTPS-only playlists: PiShow India (`in_pishow`, 92 ch, 48 HD/720p+ including Telugu news/devotional), Doordarshan India (`in_doordarshan`, 35 ch incl. HD), The Roku Channel (`roku_all`, 263 ch), and Tubi TV (`tubi_all`, 177 ch + EPG).
  - Enable `in-pishow` and `in-doordarshan` by default alongside Telugu, Samsung TV Plus India, Movies, and News.
- **Live TV DTH Overhaul (`IptvScreen.kt`, `IptvPlayerScreen.kt`, `IptvRepository.kt`):**
  - Replace the buried floating filter pill and tangled 3-section sidebar with an **always-reachable top DTH strip**: compact header (`Back`, `Live TV`, `Search`, `Sort`, `Refresh`, `Sources`) + clean filter row (`Source`, `All`, `HD`, `Favorites`, `Recent`, `HTTPS only`, + horizontally scrollable category chips) with deterministic Up/Down D-pad navigation straight into a full-width dense 2-column grid (long titles never truncate thanks to placing pills on line 2 when EPG text is absent).
  - Upgrade `IptvPlayerScreen`: plain-English DTH wording (remove `"zap"`), **numeric channel entry (`0–9`)**, **Last / Recall channel**, **recent-channel tracking**, **in-player Guide drawer with filter tabs** (`All`, `Favorites`, `Recent`, `HD`), and clean mini-banner hints.
- **Live TV Home Rows (`ComposeHomeRepository.kt`, `MatrixHomeScreen.kt`, `MatrixSettingsPages.kt`, `MatrixPrefs.kt`):**
  - Add cached `Live TV · Favorites` and `Live TV · Featured HD` rows (using existing `HOME_LIVE_TV_ENABLED` pref, zero cold-start network I/O). Clicking any card opens `IptvPlayerScreen` directly.
- **TV Listings Diagnostics (`TvFeed.java`, `MatrixAppGridScreen.kt`, `MatrixSettingsPages.kt`):**
  - Inspect published channel counts per package in `TvFeed.publishedCounts(context)` so `App channels on Home` labels which apps actually share rows (`Publishes N`) vs none, shows `READ_TV_LISTINGS` status cleanly, and notes Google TV / YouTube TV exclusivity honestly.
- **Prevent Ambient Screensaver During Live TV (`IptvPlayerScreen.kt`, `MatrixHomeScreen.kt`):**
  - Apply `view.keepScreenOn = true` and `FLAG_KEEP_SCREEN_ON` directly to the player's focused `Dialog` window (`DialogWindowProvider`) as well as the unwrapped `Activity` window, and report `"iptv-player"` to `pageChanged` so Matrix's own idle clock never fires over playback launched from Home rows.
- **Cleanup & Combined Tests:**
  - Remove unreachable overlay filter button, dead jargon strings, and duplicate helpers; consolidate focused tests across `MatrixSurfacePolicyTest`, `IptvPlaylistTest`, `IptvEpgTest`, `IptvRepositoryTest`, and `HomeRowsTest`.
