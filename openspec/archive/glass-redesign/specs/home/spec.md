## ADDED Requirements

### Requirement: Held toolbar refraction

Home SHALL prepare a rounded toolbar sample from the current held wallpaper frost. The lens SHALL leave the centre unshifted, displace samples toward the interior along the rim, and retain only a bounded crop. The renderer SHALL prepare the crop off main on backdrop or geometry change. Focus, clock updates and scroll events SHALL reuse the current preparation.

#### Scenario: Qualified Home runs on Android 12 or 12L

- **WHEN** the toolbar has verified frost and the device reaches FULL
- **THEN** the toolbar SHALL use the prepared CPU lens.

#### Scenario: Qualified Home runs on Android 13 or newer

- **WHEN** the toolbar has verified frost and the device reaches FULL
- **THEN** the toolbar SHALL use the prepared AGSL lens.

### Requirement: Verified toolbar material

The toolbar SHALL derive its contrast treatment from the same bitmap it draws, using the existing filter-padded extrema, wallpaper dim, and chrome solver. The toolbar SHALL use verified frost if the lens is pending, unavailable, revoked or fails. When the current backdrop cannot be verified, it SHALL draw a solid contrasting pair.

#### Scenario: Wallpaper changes while a crop is preparing

- **WHEN** a new wallpaper or geometry replaces the request
- **THEN** a stale lens and its measured colors SHALL be ineligible for drawing.

#### Scenario: Qualification fails or the device selects CHEAP

- **WHEN** qualification is unavailable or revoked
- **THEN** the toolbar SHALL use verified frost when available.
- **WHEN** the device selects CHEAP
- **THEN** the toolbar SHALL stay solid.

#### Scenario: The lens cannot prepare the current crop

- **WHEN** lens preparation fails or rejects its geometry
- **THEN** verified frost SHALL remain eligible and the toolbar SHALL use a solid pair if frost cannot be verified.

#### Scenario: Home scrolls or becomes inactive

- **WHEN** Home scrolls
- **THEN** the toolbar SHALL use a solid pair and preserve its current raster request.
- **WHEN** Home is inactive and settled
- **THEN** the toolbar SHALL use verified frost when available.

### Requirement: Existing glass surfaces

Favorites and Now Playing SHALL keep the shared cached frost treatment. Toolbar refraction SHALL sample the held wallpaper only. Content, control geometry, focus routing, wallpaper swaps, theme persistence and optional dialog and playback integrations SHALL retain their existing behavior.
