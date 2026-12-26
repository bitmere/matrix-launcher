# Matrix Home glass and scrims

## Why

On the TCL Android 12 TV, a strong toolbar fill suppresses visible wallpaper frost. The clock, Favorites titles, and channel captions sit over rectangular dark patches. Favorites banners and channel artwork also start on different rails, and the first channel is clipped at rest.

## Change

- Let the dimmed wallpaper frost show through the rounded toolbar, Favorites dock, and optional Now Playing panel. Pair toolbar and playback controls with colors chosen against their local crop.
- Draw Home text with a glyph shadow and a shared foreground for each group. Use a broad feather behind a section when its wallpaper crop needs extra contrast.
- Align Favorites and channel artwork to a shared nominal rail. Tighten the preview when space is short and size Home artwork against the measured caption and safe viewport.
- Report measured artwork, heading, and caption bounds in the existing opt-in Home dump.
