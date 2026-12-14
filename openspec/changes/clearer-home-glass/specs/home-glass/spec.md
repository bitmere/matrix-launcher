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

### Requirement: Artwork transitions
Home SHALL blend the outgoing and incoming wallpaper when transitions are available.

#### Scenario: Focus settles on a different movie
- **WHEN** the new image is ready
- **THEN** blend it beneath the title, release old artwork after the fade and respect reduced motion

### Requirement: Clear lens and quiet focus
The toolbar and settled favorites dock SHALL sample the decoded backdrop on supported TVs.

#### Scenario: Focus holds on an app
- **WHEN** motion is available
- **THEN** drift only 36 degrees on entry and reserve slow repeated motion for the full tier

## MODIFIED Requirements

### Requirement: Home glass clarity
Home SHALL preserve readable controls while revealing more wallpaper detail on API 33+.

#### Scenario: Settled Home
- **WHEN** the wallpaper is ready on API 33 or later
- **THEN** use 4 dp cached frost and 12% dark toolbar tint before contrast correction

#### Scenario: Android 12 or 12L
- **WHEN** Home renders on API 31 or 32
- **THEN** use the same 4 dp frost with CPU refraction and transparent resting controls

### Requirement: Panel navigation
Pages sharing the launcher panel SHALL keep one active focus tree during navigation.

#### Scenario: Push or pop a page
- **WHEN** navigation depth changes with transitions enabled
- **THEN** slide incoming content in the navigation direction without retaining the outgoing page

#### Scenario: Reduced motion
- **WHEN** transitions are disabled
- **THEN** show the incoming page at its final position immediately
