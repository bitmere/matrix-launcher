## ADDED Requirements

### Requirement: IPTV uses a playlist the person provides

Matrix SHALL offer IPTV from a public playlist choice, a saved M3U playlist address, or a playlist file the person picks. The launcher SHALL NOT resolve streams or ship a paid-provider channel list.

#### Scenario: No playlist saved
- **Given** IPTV has no saved playlist
- **When** the IPTV page opens
- **Then** the page offers public playlists, a playlist address, and a playlist file, and it shows no channels

### Requirement: A channel opens in an installed player

Selecting a channel SHALL open that channel's stream address in an installed player. Matrix SHALL NOT add a playback engine.

#### Scenario: Channel selected
- **Given** a loaded playlist with a channel
- **When** the channel is selected
- **Then** Matrix starts a view intent for that channel's stream address

### Requirement: Playlist addresses stay private

The saved playlist address SHALL be treated as a secret. Backups SHALL omit it.

#### Scenario: Backup export
- **Given** a saved playlist address
- **When** settings are exported
- **Then** the backup does not contain the playlist address
