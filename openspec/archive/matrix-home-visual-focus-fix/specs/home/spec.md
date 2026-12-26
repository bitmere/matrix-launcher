## ADDED Requirements

### Requirement: The Home list stays below the pinned header

Home SHALL start the clipped list viewport 16 dp below the measured header and give the list an initial 12 dp inset. The Favorites hint, title, and dock SHALL share one lazy item, with the text aligned to the 55 dp channel heading edge.

#### Scenario: A channel card takes focus

- **WHEN** D-pad navigation reveals a channel card
- **THEN** the list scrolls within its viewport, clear of the header, and the reveal uses viewport-relative bounds including the card caption.

### Requirement: Toolbar and Favorites navigation is explicit

Home SHALL route Down from each toolbar tool to the retained favorite, the first favorite when there is no retained tile, or Edit Favorites when the dock is empty. It SHALL reveal a detached target before requesting focus and cancel a pending move when Home or the source loses focus. Home and Back reset SHALL retain their existing default destinations.

#### Scenario: A short viewport detaches Favorites

- **WHEN** a fresh Down starts on a toolbar tool and the dock target is outside the lazy viewport
- **THEN** Home reveals the Favorites item and target tile and directs focus there from that one press.

#### Scenario: Focus returns from Favorites

- **WHEN** Up starts in Favorites
- **THEN** focus returns to the last toolbar tool, or Inputs if there is no remembered tool. When Now Playing is present, the first Up reaches Now Playing and the next Up reaches the toolbar.

### Requirement: Home glass is limited to the toolbar tray

The toolbar SHALL use a wrap-content tray with 28 dp corners, 8 dp padding, a partial 0.75 dp rim, a soft shadow, and local contrast for labels and glyphs. The clock SHALL have a separate contrast fade. The Favorites dock SHALL keep its existing geometry and use a zero-blur decorative wash.

#### Scenario: A qualified device displays Home

- **WHEN** the Home toolbar has a ready wallpaper on API 31 or earlier
- **THEN** it uses cached 18 dp frost at 0.38 opacity, including on API 31 with FULL qualification.
- **WHEN** active Home qualifies for FULL on API 32 or later and the wallpaper is ready
- **THEN** the tray uses one 14 dp live blur at 0.42 opacity and samples only the wallpaper backdrop.
- **WHEN** the wallpaper is unavailable or Home uses CHEAP
- **THEN** the tray uses a contrast-backed local fill.

#### Scenario: Home shows a wallpaper

- **WHEN** the Home backdrop draws a wallpaper
- **THEN** its top, middle, and bottom dim stops are 0.46, 0.22, and 0.62, with local contrast fades behind the Favorites and channel labels and poster captions.

### Requirement: Home reports opt-in diagnostics

The `--matrix-ui` dump SHALL report the effective material tier, tray path, qualification result, wallpaper and frost readiness, and generation. It SHALL enable recording of the last vertical key move's source, target, and outcome without exposing content identifiers.

#### Scenario: A toolbar Down is inspected

- **WHEN** a diagnostic dump enables tracing and a Down is sent from the toolbar
- **THEN** the next dump shows the tool and the destination or the reason the move stayed, was deferred, or was cancelled.
