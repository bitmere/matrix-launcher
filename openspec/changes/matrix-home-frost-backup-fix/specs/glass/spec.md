# Glass frost clipping

## ADDED Requirements

### Requirement: Frost draws are clipped to their own surface
Every `drawFrost` call SHALL draw only inside its own surface bounds. The
shared `matrixGlassSurface` modifier SHALL apply an explicit local clip
around the frost background draw while keeping full-window sampling
coordinates so the wallpaper crop stays aligned. No frost draw SHALL paint
outside its surface, including the floating Home header in STATIC/FROST
tier, panels, and Now Playing.

#### Scenario: Header frost over populated Home
- GIVEN a bright wallpaper with a ready frost bitmap and populated Home rows
- WHEN the header renders in STATIC tier (frost, no live blur)
- THEN the header shows its frost + tint only inside the header rectangle
- AND the Favorites title, app rows, and channel rows below remain visible.

#### Scenario: Tier fallback and missing wallpaper
- GIVEN a FULL→STATIC fallback, CHEAP tier, or no wallpaper
- WHEN the header renders
- THEN no frost bitmap paints outside the header, and CHEAP / missing
  wallpaper render their solid material only inside the header.

### Requirement: Frost regression test
A rendering regression test SHALL render a small elevated frost surface
above known contrasting content and assert pixels outside the surface are
unchanged. It SHALL cover STATIC populated/empty Home, FULL→STATIC
fallback, CHEAP, and missing wallpaper as far as JVM tests allow, and SHALL
state plainly that it is not on-device coverage.

#### Scenario: Overdraw caught by the test
- GIVEN the pre-fix unclipped draw
- WHEN the regression test runs
- THEN it fails on pixels changed outside the frost surface.
