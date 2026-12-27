# Spec: Live TV DTH UX, Home Rows, TV Listings Diagnostics & Pre-Android 12 Glass

## Requirements
1. `toolbarWarpBackend(tier, sdkInt)` returns `ToolbarWarpBackend.CPU` for all non-`CHEAP` tiers on API 26–32 (and `AGSL` only for API 33+ `FULL`).
2. `IptvPlaylist.BUILT_IN_SOURCES` includes verified HTTP-200 HTTPS playlists `iptv-org-pishow`, `iptv-org-doordarshan`, `roku-all`, and `tubi-all` (41 total), with `iptv-org-pishow` and `iptv-org-doordarshan` enabled by default.
3. `IptvScreen` keeps Source, Filters (`All`, `HD`, `Favorites`, `Recent`, `HTTPS only`), and Category controls in always-reachable top horizontal rows above the 2-column grid with no buried bottom-right D-pad-only filter pill.
4. `IptvPlayerScreen` uses clear plain-English DTH wording (no `"zap"`), supports numeric channel entry (`0–9`), Recall/Last channel switching, and a filterable in-player Guide drawer (`All`, `Favorites`, `Recent`, `HD`).
5. When `HOME_LIVE_TV_ENABLED` is enabled and cached IPTV playlists/favorites exist, Home injects cached `Live TV` rows whose cards launch `IptvPlayerScreen` directly without network I/O on cold start.
6. `App channels on Home` displays per-app shared row counts and clear `READ_TV_LISTINGS` / Google TV / YouTube TV exclusivity guidance.
