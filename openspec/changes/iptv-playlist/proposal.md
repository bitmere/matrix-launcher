# IPTV playlist

## Why

Several open-source Android TV launchers let a person add their own live-TV playlist. Matrix Launcher currently opens catalog titles in an installed media app and has no IPTV channel list.

## What changes

- Add an optional IPTV page under Home settings.
- Offer public iptv-org playlists for India, the United Kingdom, the United States, news, sports, kids, documentary, and music.
- Accept an M3U playlist from an http or https address, or from a file the user picks.
- Show channel groups and channel names on the TV remote.
- Open a selected channel in an installed player. Matrix does not play the stream itself.
- Keep the playlist address out of backups, because those addresses often include a login.
- Allow http playlist downloads, since many user playlists are still published that way.

## Non-goals

- No paid-provider channel dump, account, or stream resolver. The full world iptv-org index stays out because it exceeds the playlist size and channel bounds.
- No in-app playback engine, recording, or TV guide grid.
- No Xtream Codes login form in this change.
