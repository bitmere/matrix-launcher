## ADDED Requirements

### Requirement: IPTV uses a playlist the person provides

Matrix SHALL offer IPTV only after the person saves an M3U playlist address or picks a playlist file. The launcher SHALL NOT ship channels or resolve streams.

#### Scenario: No playlist saved
- **Given** IPTV has no saved playlist
- **When** the IPTV page opens
- **Then** the page offers a playlist address and a playlist file, and it shows no channels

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
