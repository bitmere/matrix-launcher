## ADDED Requirements

### Requirement: Home glass preserves the wallpaper sample

The toolbar SHALL use a clipped, window-aligned sample with the Home wallpaper dim, a low theme tint, a directional 0.75 dp rim, and a soft shadow. The toolbar SHALL select one foreground for labels and idle glyphs, with a paired focused face and glyph. The contrast check SHALL evaluate the same rounded fill that is drawn.

#### Scenario: Home has decoded wallpaper

- **WHEN** the toolbar selects cached frost, including on API 31
- **THEN** its material starts from the full-opacity dimmed frost sample under the tray.
- **WHEN** qualified active Home selects live Haze
- **THEN** the effect samples only the wallpaper source.
- **WHEN** playback is available
- **THEN** Now Playing uses the shared local glass treatment and keeps its text and playback controls sharp.

#### Scenario: Home has no ready frost or selects CHEAP

- **WHEN** the toolbar or Now Playing cannot sample wallpaper frost
- **THEN** it uses a stable theme foreground and backing pair that meet the contrast targets.

### Requirement: Home text uses local contrast

The clock group, Favorites group, channel headings, and channel captions SHALL use one foreground per group and a glyph shadow. The sampled contrast targets SHALL be 3:1 for the large clock and selected-app title, and 4.5:1 for the smaller text. Home SHALL retain the current treatment during scrolling and use a broad center-feathered section adjustment when one foreground alone cannot meet the targets.

#### Scenario: A text section spans dark and light wallpaper

- **WHEN** the cached crop contains both bright and dark samples that need a backdrop adjustment
- **THEN** the adjustment fades continuously from its center to zero across the section.

### Requirement: Favorites and channels share an artwork rail

Home SHALL use a 62 dp nominal painted artwork and heading rail. The Favorites tray SHALL keep its optical inset and use one clipped cached frost sample with a lighter wash and a faint rim when frost is available. Favorites artwork and its focus effects SHALL stay sharp.

#### Scenario: The first Favorites banner and first channel are visible

- **WHEN** the layout settles
- **THEN** the opt-in Home dump exposes the fitted banner frame, the first channel heading, and the channel artwork bounds for comparison.

### Requirement: Focused Home posters reveal their artwork and title

Home SHALL measure the available list height and the complete card caption. The default artwork preference and aspect ratio SHALL apply wherever the card fits. Compact Home rows SHALL cap artwork height when needed to reveal the artwork and both title lines, and allow room for metadata and summary when they fit. The first channel SHALL use tighter spacing when the available height would leave an abrupt preview.

#### Scenario: A poster takes focus on a short viewport

- **WHEN** a D-pad move focuses a Home poster
- **THEN** the measured card bounds include the artwork and both title lines. The opt-in Home dump reports the artwork, title, and list bounds for verification.
