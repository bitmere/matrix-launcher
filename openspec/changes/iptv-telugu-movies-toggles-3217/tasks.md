# Tasks — `iptv-telugu-movies-toggles-3217`

- [x] Verify Telugu, Hindi, Tamil, Movies, Samsung TV Plus (IN/US), Pluto TV, Plex, Series, Classic, and Comedy URLs return HTTP 200 and live `#EXTM3U` streams.
- [x] Add all 23 verified sources and `DEFAULT_ENABLED_SOURCE_IDS` in `IptvPlaylist.java`.
- [x] Add `enabledSourceIds` / `toggleSourceEnabled` persistence in `IptvRepository.kt`.
- [x] Add `ON` / `OFF` toggles in `IptvSourcesScreen` and source chip switcher in `IptvScreen`.
- [x] Add `MimeTypes.APPLICATION_M3U8` hint and HLS fallback retry in `IptvPlayerScreen.kt`.
- [ ] Run structure audit, Python tests, unit tests, lint, and preview build.
- [ ] Install preview on TCL TV and verify REAL live playback of Telugu (`6TVTelugu` 1080p) and Samsung TV Plus India.
