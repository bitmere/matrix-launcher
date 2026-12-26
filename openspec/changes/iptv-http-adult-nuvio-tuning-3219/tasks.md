# Tasks (`3.3.0`)

- [x] Add `network_security_config.xml` and reference it in `AndroidManifest.xml`.
- [x] Add `MatrixPrefs.IPTV_ALLOW_HTTP` (default `false`), `IPTV_AUDIO_LANG`, and `IPTV_EPG_ENABLED` (default `true`).
- [x] Expand `IptvPlaylist.BUILT_IN_SOURCES` with 14 verified non-empty `iptv-org` playlists (total 37 built-in sources).
- [x] Add Android-free `IptvEpg.java` and streaming `XmlPullParser`/gzip `IptvEpgRepository.kt` with `6 h` disk cache.
- [x] Redesign `IptvScreen.kt` into a 2-pane TiviMate/NuvioPlusIPTV-style browser with EPG progress bars and focus-aware pills.
- [x] Upgrade `IptvPlayerScreen.kt` with Audio/CC real-track picker, in-player quick channel drawer, `DefaultLoadControl` tuning, and opt-in `Allow HTTP & play`.
- [x] Verify live on TCL Smart TV Pro (`192.168.88.8:5555`): 16-row grid, live `Samsung TV Plus · India` EPG (`RAPCHIK SWAG`), drawer, HTTP 1080p stream (`Discovery Channel (India) HD`), and `0.00%` legacy jank (`9 ms` GPU).
- [x] Update `IptvEpgTest.java`, `IptvPlaylistTest.java`, `IptvRepositoryTest.kt`, `version.properties`, `README.md`, and `CHANGELOG.md` to `3.3.0` (`versionCode=230`).
- [x] Pass `tools/audit_structure.py`, Python `tools/` tests, `:core:test`, `:app:testDebugUnitTest`, `:app:lintRelease`, and `:app:assemblePreview`.
