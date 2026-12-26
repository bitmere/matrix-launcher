# IPTV Clarity, Info Panel & Filter Navigation Specification

## Requirements
- `IptvPlayerScreen` MUST render video using `SURFACE_TYPE_TEXTURE_VIEW` inside an edge-to-edge `Dialog` so Compose HUD, subtitles, info details, loading, and error overlays remain visible above video on Android TV compositors.
- `IptvPlayerScreen` MUST keep remote keys working after HUD auto-hide, handle `INFO`/`GUIDE`/`MENU`/`CAPTIONS`/media keys and `Left`/`Right` wake-up, display live ExoPlayer metadata (resolution, FPS, codecs, audio channels, subtitle count, wall clock), and expose a toggleable **Info** panel.
- `IptvPlaylist` MUST stay Android-free, parse resolution/clarity ranks and labels, `[Geo-blocked]`/`[Not 24/7]` flags, `tvg-chno`, and `#EXTVLCOPT` `http-user-agent`/`http-referrer` headers (stripping malformed duplicate prefixes), and sort highest clarity (`4K`/`1080p`/`720p`/`HD`) first by default.
- `IptvScreen` and `IptvSourcesScreen` MUST jump focus back to the search/filter bar on `Back`, `Menu`, or `Search` when scrolled or focused inside the list, and show a **↑ Filters** shortcut while scrolled.
- `IptvScreen` MUST display a 2-column channel grid with clean names, quality/status badges, **All enabled** combined source view, **HD / 1080p+** filter, sort cycling, and **Hide HTTP/Geo** filtering using shared `MatrixButton` controls.
