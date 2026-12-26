## MODIFIED Requirements

### Requirement: Held toolbar refraction

Home SHALL prepare a rounded toolbar sample from the current held wallpaper frost. The lens SHALL leave the centre unshifted, displace samples toward the interior along the rim, and retain only a bounded crop. The renderer SHALL prepare the crop off main on backdrop or geometry change. Focus, clock updates and scroll events SHALL reuse the current preparation.

#### Scenario: Home runs on Android 12 or 12L with held frost

- **WHEN** the current toolbar has usable held frost and the material tier allows wallpaper work
- **THEN** the CPU lens SHALL be eligible in STATIC and FULL.

#### Scenario: Home runs on Android 13 or newer with held frost

- **WHEN** the device qualifies for FULL and the toolbar has usable held frost
- **THEN** the AGSL lens SHALL be eligible.

#### Scenario: The lens or its contrast envelope is unavailable

- **WHEN** the lens is pending, unavailable, revoked, or late
- **THEN** the toolbar SHALL draw verified frost if available and a solid contrasting pair otherwise. CHEAP SHALL use the solid treatment.

## ADDED Requirements

### Requirement: Bounded graphics readback

On API 33 and newer, the toolbar and GPU qualifier SHALL poll valid fences with zero-duration waits and cancellable delays. The toolbar SHALL accept an empty fence while within budget. The qualifier SHALL require a valid signaled fence for a qualifying sample. The toolbar SHALL enforce its 100 ms monotonic readback deadline through image acquisition, fence completion, plane mapping, and raster copy. Home SHALL retain its 250 ms caller wait and the renderer slot SHALL stay occupied through native teardown.

#### Scenario: A fence is still unsignaled at the deadline

- **WHEN** the toolbar fence remains unsignaled when its readback budget expires
- **THEN** Home SHALL keep the verified fallback and the slot SHALL become available after teardown.
- **WHEN** the qualifier reaches its sample deadline without verified completion
- **THEN** that probe SHALL fail qualification.

#### Scenario: Raster work completes late

- **WHEN** mapping or copying finishes after the toolbar deadline
- **THEN** the renderer SHALL discard any allocated output and the late raster SHALL be ineligible for display.

### Requirement: Verified, localized text contrast

Home SHALL share a backing that feathers to transparent on both axes across the clock, Favorites and channel headings, status text, and poster captions. Each poster backing SHALL remain inside its own caption band. Every repaired text backing SHALL meet `GlassContrast.text` over the actual painted composite beneath its text, with the measured envelope matched to the current source and geometry when relying on wallpaper sampling.

#### Scenario: Bright wallpaper is visible behind text

- **WHEN** the wallpaper envelope is current
- **THEN** the treatment SHALL use the bounds of the filtered, dimmed wallpaper and the opacity actually painted beneath the text, allowing a clear background where the text already passes.

#### Scenario: A measurement is unavailable, stale, or moving

- **WHEN** a text band is newly visible, moving, off the sampled area, or awaiting current wallpaper measurements
- **THEN** Home SHALL keep the local feather geometry and use a tone that passes over a worst-case backdrop. No backing SHALL extend across the poster artwork or rail.

#### Scenario: Search or a list shows a media-type badge

- **WHEN** a media-type badge is painted over artwork in Home or a secondary grid
- **THEN** it SHALL use the same opaque foreground and fill pair with contrast of at least `GlassContrast.text`, independent of artwork and imported theme colors.

### Requirement: Favorites frost and compact Home reveal

The Favorites dock SHALL use the shared held frost under a stronger neutral tint. Home SHALL prefer an anchor that keeps the Favorites heading and dock visible together when they fit, including when the Now Playing row precedes them. The first channel preview SHALL account for heading, caption, and focus space. Home SHALL measure caption text before sizing poster artwork, retaining the normal width and line count of the text.

#### Scenario: The compact initial viewport can fit a full preview

- **WHEN** the heading, caption, minimum artwork, and focus margins fit after the preceding rows
- **THEN** the preview SHALL use that available budget for artwork and keep its heading and captions in view.

#### Scenario: The compact initial viewport cannot fit a full preview

- **WHEN** preceding rows leave insufficient room for a complete preview
- **THEN** standard row reveal SHALL make the channel available by D-pad. Very short viewports SHALL prioritize revealing the title and retain the complete caption in the scrollable item.

### Requirement: Persistent toolbar labels and legible playback progress

Every visible toolbar command SHALL show its label in its existing slot in every focus state. Playback progress SHALL use a 4 dp dark track and a white indicator. A positive fraction SHALL draw a mark at least as wide as the track is tall when space permits. The progress semantics SHALL continue to report the actual fraction.

#### Scenario: Focus leaves the toolbar

- **WHEN** a different surface has D-pad focus
- **THEN** visible toolbar labels SHALL remain painted.

#### Scenario: Watched progress is small

- **WHEN** a poster has a small positive watched fraction
- **THEN** its progress marker SHALL remain visible without rounding the fraction reported to accessibility.

### Requirement: AI Discovery results remain reachable

A provider's summary SHALL occupy a bounded share of the remaining results height. The media results heading and grid SHALL remain reachable independently of summary length. The summary title and body SHALL each meet `GlassContrast.text` on the opaque fill actually painted under them. Overflowing summary text SHALL be accessible with D-pad scrolling while the summary has focus. At either scroll boundary, D-pad movement SHALL allow focus to leave in that direction. When the bounded share cannot fit the title and two body lines, Home SHALL replace the inline summary with a compact Read action that opens the full summary in a dialog at 85% height capped at 720 dp. Closing the dialog or pressing Back SHALL return focus to the Read action. The compact heading SHALL use a compact action and keep at least a third of the remaining results height for the media grid.

#### Scenario: A long summary arrives with recommended titles

- **WHEN** the summary exceeds its available height
- **THEN** the result heading and grid SHALL retain their viewport space and the full summary SHALL remain available to read.

#### Scenario: A long summary arrives on a short viewport

- **WHEN** the bounded share cannot fit the title and two body lines
- **THEN** the heading SHALL show a compact Read action instead of the inline summary, the grid SHALL keep at least a third of the remaining results height, opening Read SHALL show the full summary in a dialog, and closing the dialog SHALL return focus to the Read action.
- **AND** pressing D-pad Down at the end of the dialog summary SHALL close the dialog and return focus to the Read action.
