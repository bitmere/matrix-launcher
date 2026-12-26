# Telugu, Movies, FAST IPTV Sources & Source Toggles (`3.2.17`)

## Changes
- Expanded `IptvPlaylist.BUILT_IN_SOURCES` to 23 verified HTTP-200 free/open-source playlists including **Telugu** (`tel.m3u`, 69 ch), **Samsung TV Plus · India** (204 ch), **Movies** (`iptv-org` + Free-TV curated), **Pluto TV** (466 ch), **Plex Live TV** (703 ch), **Samsung TV Plus · US** (593 ch), **Hindi**, **Tamil**, **Series**, **Classic**, and **Comedy**.
- Enabled Telugu, Samsung TV Plus · India, Movies, Movies (Free-TV Curated), and News by default (`MatrixPrefs.IPTV_ENABLED_SOURCES`).
- Added per-source `ON` / `OFF` toggling in `IptvSourcesScreen` and an enabled-sources chip bar inside `IptvScreen`.
- Added `MimeTypes.APPLICATION_M3U8` detection (`IptvPlaylist.likelyHls`) and automatic HLS retry on `ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED` in `IptvPlayerScreen` so extension-less `jmp2.uk` FAST redirects play natively in Media3 ExoPlayer.
