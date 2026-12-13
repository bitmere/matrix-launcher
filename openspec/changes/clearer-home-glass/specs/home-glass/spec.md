## ADDED Requirements

### Requirement: Cinematic Home
The launcher SHALL allow viewers to opt in to focused title artwork and details in Wallpapers.

#### Scenario: A title is focused
- **WHEN** focus settles on a channel title
- **THEN** show available metadata and use a suitable landscape image with the existing glass sampler

#### Scenario: Artwork cannot be used
- **WHEN** the image is missing, too small or portrait, or the TV is in safe mode
- **THEN** retain the usual wallpaper or safe background and keep playback available

### Requirement: Focus and scrolling
Search SHALL prioritize movie results without reserving a fixed app shelf.

#### Scenario: Mixed results
- **WHEN** both installed apps and titles match
- **THEN** focus the first title and place apps after titles in the scrolling grid

## MODIFIED Requirements

### Requirement: Home glass clarity
Home SHALL preserve readable controls while revealing more wallpaper detail on API 33+.

#### Scenario: Settled Home
- **WHEN** the wallpaper is ready on API 33 or later
- **THEN** use 4 dp cached frost and 12% dark toolbar tint before contrast correction

#### Scenario: Android 12 or 12L
- **WHEN** Home renders on API 31 or 32
- **THEN** use the same 4 dp frost with CPU refraction and transparent resting controls
