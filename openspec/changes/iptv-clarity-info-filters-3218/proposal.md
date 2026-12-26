# IPTV Live Info, Filter Navigation, Clarity Sorting & 2-Column Grid (`3.2.18`)

## Why
Users reported three major issues in `3.2.17`:
1. Playback info/HUD was invisible or hard to summon while watching live IPTV streams.
2. Scrolling down the channel or source list made re-filtering tedious because D-pad Up had to traverse every row to reach the top.
3. The channel list felt sparse/empty, repeated boilerplate text on every row, lacked quality/warning metadata, failed on `#EXTVLCOPT` header-gated streams, and was alphabetically unsorted instead of showing highest clarity (`4K` / `1080p` / `720p` / `HD`) first.

## Changes
- **Player (`IptvPlayerScreen.kt`, `MatrixHomeScreen.kt`)**: switch `PlayerSurface` to `SURFACE_TYPE_TEXTURE_VIEW` inside an edge-to-edge `Dialog`, preserve root focus after HUD fade-out, handle `INFO`/`GUIDE`/`MENU`/`CAPTIONS`/media keys and `Left`/`Right` wake-up, apply per-stream `#EXTVLCOPT` `User-Agent`/`Referer`, and add live ExoPlayer stats (resolution, FPS, codec, audio channels, subtitle count, clock) plus a toggleable **Info** details panel.
- **Core parser & sorting (`IptvPlaylist.java`)**: extract resolution/clarity rank and labels, `[Geo-blocked]`/`[Not 24/7]` flags, `tvg-chno`, clean display names, and `#EXTVLCOPT` headers (including duplicate-prefix cleanup); add `SortMode` (`CLARITY` default: `4K → 1080p → 720p → HD → 576p → 480p → 396p → 360p → SD → 240p → unlisted`), `HD_GROUP_FILTER`, `ALL_ENABLED_SOURCE_ID`, and optional geo/HTTP filtering.
- **Browser & repository (`IptvScreen.kt`, `IptvRepository.kt`)**: add parallel `loadAllEnabledChannels`, persist sort mode and `hideUnplayable`, replace the sparse single-column list with a 2-column grid showing quality/group/source/`GEO`/`HTTP` badges, add **All enabled**, **HD / 1080p+**, **Sort**, and **Hide HTTP/Geo** chips, and jump back to filters on `Back`/`Menu`/`Search` (plus a **↑ Filters** button while scrolled) in both `IptvScreen` and `IptvSourcesScreen`.
