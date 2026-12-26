# IPTV Live TV feature & free sources

## Why
Users want to watch live free-to-air TV directly from Matrix Launcher using a remote control, without installing a separate IPTV app first.

## Changes
- **Android-free core parser (`core/.../IptvPlaylist.java`):** parses M3U/M3U8 playlists (`#EXTINF`, `tvg-id`, `tvg-name`, `tvg-logo`, `group-title`, `#EXTGRP`, BOM/CRLF, safe HTTP/HTTPS validation, deduplication, capped at `2500` channels), groups/filters channels, and ships 12 verified HTTP-200 public free-to-air sources: Free-TV (Curated FTA), iptv-org categories (News, Movies, Sports, Entertainment, Music, Kids, Documentary), iptv-org countries (India, United States, United Kingdom), and iptv-org Global Index.
- **Repository (`app/.../iptv/IptvRepository.kt`):** downloads and caches playlists off the main thread (`6 h` TTL + offline stale fallback, `12 MB` read cap), persists active source, custom M3U URLs, favorites, and last channel in `SharedPreferences`.
- **Pure-Compose live player (`app/.../iptv/IptvPlayerScreen.kt`):** built-in **Media3 ExoPlayer `1.11.2` + `PlayerSurface`** (`SURFACE_TYPE_SURFACE_VIEW`, zero `AndroidView` wrapper) with D-pad channel up/down zapping, auto-hiding translucent HUD (`Prev`, `Play/Pause`, `Next`, `Mute`, `Favorite`, `External player`, `Channels`), `FLAG_KEEP_SCREEN_ON`, lifecycle pause/release, and friendly HTTP-blocked / stream-error recovery.
- **Browser & source manager (`app/.../iptv/IptvScreen.kt`):** D-pad-first channel search, group/favorites filter chips, favorite toggling (hold OK), source switcher, and custom M3U URL form using shared Matrix controls.
- **Entry points:** Live TV quick icon in the Home header toolbar (toggleable via Settings → Appearance), `Live TV (Free IPTV)` in Inputs, and `Live TV & IPTV` in Home settings.
