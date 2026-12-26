# Live TV 3.3.0: 2-Pane Browser, EPG Guide, Audio/CC Picker, Quick Drawer & Opt-in HTTP

## Why
Combined the full Live TV upgrade requested across research and live TCL TV testing into `3.3.0`:
1. The stacked Live TV browser only showed 6 channels at 1080p; a 2-pane sidebar layout displays 16 channels at once.
2. Users needed selectable audio tracks (`C.TRACK_TYPE_AUDIO`) alongside subtitles (`C.TRACK_TYPE_TEXT`), showing only the real tracks in the playing stream.
3. Picking another channel shouldn't stop live video; a translucent quick drawer solves in-player zapping.
4. Verified streaming XMLTV EPG feeds (`Samsung TV Plus · India`, `Pluto TV`, `Plex`, India `epgshare01` `IN4`/`IN1`, plus playlist `#EXTM3U url-tvg`) add live "Now / Next" context with minimal RAM.
5. Free-to-air `http://` streams should work via explicit opt-in (`MatrixPrefs.IPTV_ALLOW_HTTP`, default `false`).
6. Added 14 verified non-empty `iptv-org` playlists (1,083 live channels); omitted empty `0 ch` `categories/xxx.m3u`.

## Changes
- **2-pane browser & focused pill contrast (`IptvScreen.kt`)**: single compact top bar, left sidebar (`Sources`, `Filters`, `Categories`), taller 2-column grid (16 visible rows at 1080p), EPG **Now playing** + live progress bars, and focus-aware dark-on-light pill colors.
- **Unified Audio & Subtitles picker (`IptvPlayerScreen.kt`, `MatrixPrefs.kt`, `IptvRepository.kt`)**: 2-column overlay listing only real audio/subtitle tracks present in the stream, with persisted preferred languages and HUD auto-hidden while the picker is open.
- **In-player quick channel drawer (`IptvPlayerScreen.kt`)**: translucent left-side drawer over live video (`Channels`, `DPAD_LEFT` when HUD hidden, or `GUIDE`/`TV_CONTENTS_MENU`) plus streamlined 8-pill bottom bar and `Open in external player` inside `Stream info`.
- **Streaming XMLTV EPG (`IptvEpg.java`, `IptvEpgRepository.kt`, `IptvRepository.kt`)**: Android-free model/matcher/parser + `XmlPullParser`/gzip streaming fetcher with `6 h` disk cache and **EPG guide: ON/OFF** toggle in **IPTV sources**.
- **Opt-in HTTP & 14 new playlists (`network_security_config.xml`, `AndroidManifest.xml`, `IptvPlaylist.java`, `IptvPlayerScreen.kt`, `IptvScreen.kt`)**: gated `http://` playback/fetches behind `allowHttpStreams` (default `false`) with one-tap **Allow HTTP & play**, expanded catalog to 37 verified sources, and tuned Media3 `DefaultLoadControl` (`15 s / 50 s / 2.5 s / 5 s`).
