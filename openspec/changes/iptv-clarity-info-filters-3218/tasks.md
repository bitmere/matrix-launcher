# Tasks — `iptv-clarity-info-filters-3218`

- [x] Parse clarity/resolution tags, `[Geo-blocked]`/`[Not 24/7]` flags, `tvg-chno`, clean display names, and `#EXTVLCOPT` headers in `IptvPlaylist.java`.
- [x] Add `SortMode` (`CLARITY` default), `HD_GROUP_FILTER`, `ALL_ENABLED_SOURCE_ID`, and geo/HTTP filtering.
- [x] Add parallel `loadAllEnabledChannels`, persisted sort/filter preferences, and external player header extras in `IptvRepository.kt`.
- [x] Switch `IptvPlayerScreen.kt` to `SURFACE_TYPE_TEXTURE_VIEW`, fix HUD focus retention, handle TV remote info/menu/media keys, pass per-stream headers, and add live stream info panel.
- [x] Redesign `IptvScreen.kt` into a 2-column grid with badges, sort/filter chips, and `Back`/`Menu`/`Search` jump-to-filters navigation (plus `IptvSourcesScreen`).
- [x] Add unit tests in `IptvPlaylistTest.java` and `IptvRepositoryTest.kt`.
- [ ] Run structure audit, Python tests, core unit tests, PR CI checks, and signed release workflow.
