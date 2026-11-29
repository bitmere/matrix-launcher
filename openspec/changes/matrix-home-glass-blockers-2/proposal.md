# Matrix Home glass re-audit blockers

## Why

1. Settled toolbar and Now Playing chrome can choose a translucent fill
   from coarse samples that miss a bright stripe in the rendered frost.
2. Accepted theme colours can erase the Edit Favorites action or the
   contents of focused controls. Theme preset edits can apply a different
   state from the one loaded from disk.
3. A legacy wallpaper can exceed the decode budget in Android's native
   sampling step before the scaled bitmap returns.

## Change

- Resolve cached chrome using filtered frost extrema and the wallpaper dim
  across the entire crop. Use a solid pair for LIVE and during scrolling
  or while the cached solution is stale.
- Pair the Edit Favorites label and pencil with their painted surface.
  Derive the focused foreground from the resolved accent and apply the
  parsed state when saving a theme preset edit.
- Bound the native raster using source dimensions and pixel depth before
  decoding. Derive the palette from the same bounded decode and retain the
  returned allocation check and the glass worker's stop/resume recovery.

## Out of scope

The re-audit's SHOULD-FIX items and NIT are outside this change. Rendered
contrast and native allocation traces require a device.
