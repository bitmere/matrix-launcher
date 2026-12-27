# Tasks

- [x] Audit `IptvScreen`, `IptvPlayerScreen`, `MatrixSurfacePolicy`, `TvFeed`, `ComposeHomeRepository`, `MatrixAppGridScreen`, and `IptvPlaylist`
- [x] Unlock `ToolbarWarpBackend.CPU` for API 26+ in `MatrixSurfacePolicy.kt` and verify dialog/backdrop fallbacks
- [x] Add `iptv-org-pishow`, `iptv-org-doordarshan`, `roku-all`, and `tubi-all` playlists + `tubi_epg` mapping
- [x] Redesign `IptvScreen` with top always-reachable DTH source/filter/category bars and clean 2-line channel cards (removed buried floating `↑ Filters` overlay)
- [x] Upgrade `IptvPlayerScreen` with numeric entry (`0–9`), Recall/Last channel, filterable Guide drawer, clear DTH labels, and Dialog-window `FLAG_KEEP_SCREEN_ON` + `view.keepScreenOn`
- [x] Add `recentUrls` tracking in `IptvRepository` + `HOME_LIVE_TV_ROWS_ENABLED` toggle and cached Live TV Home rows launching `IptvPlayerScreen` (suppressing Matrix `idleClock` while playing)
- [x] Add `TvFeed.publishedCounts` + `READ_TV_LISTINGS` diagnostics & Google TV/YouTube TV note in `MatrixAppGridScreen` / `MatrixSettingsPages`
- [x] Update & consolidate tests (`MatrixSurfacePolicyTest`, `CinematicHomeTest`, `IptvPlaylistTest`, `IptvEpgTest`, `IptvRepositoryTest`)
- [x] Verify green `audit_structure.py`, Python tests, Gradle `:core:test :app:testDebugUnitTest :app:lintRelease :app:assemblePreview`
