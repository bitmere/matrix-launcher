# Home glass re-audit blockers

## Requirements

### Blocker 1 — settled chrome contrast

- Cached toolbar and Now Playing chrome SHALL qualify its pair against
  per-channel extrema of the rendered frost bitmap, including neighbouring
  texels that contribute to filtering and the dim across the sampled crop.
- The pair SHALL meet 4.5:1 for labels and 3:1 for control glyphs.
- LIVE SHALL use a qualified opaque pair until the rendered blur has a
  verified contrast bound. The toolbar and Now Playing SHALL also use
  qualified solid chrome during scrolling and while their cached solutions
  do not match the current crop, map, or size.
- Sharp wallpaper text extrema SHALL include one-texel features on cell
  boundaries wherever filtering can bring them into the crop.

### Blocker 2 — theme colour pairs and preset edits

- Edit Favorites SHALL use the same resolved foreground for the label and
  pencil against its painted surface in both focus states. The pair SHALL
  meet 4.5:1.
- The theme SHALL derive a contrasting on-primary foreground from the
  resolved accent used by shared focused controls.
- A successful theme preset save SHALL apply the same resolved state that
  reloading the saved file yields.
- An explicitly imported opaque foreground on an unchanged background
  that fails the existing validation target SHALL still reject the file.

### Blocker 3 — native wallpaper decode budget

- The glass worker SHALL choose the sample size before pixel decode from the
  source dimensions and the pixel format's storage cost. The native sampled
  raster SHALL fit the decoded-bytes budget before any destination scaling.
- The worker SHALL derive the palette from the bounded decode and SHALL
  still check the returned bitmap allocation against the budget.
- A foreground trim SHALL cancel the current job and park wallpaper work.
  The next stop/resume cycle SHALL allow the same wallpaper to publish
  from a fresh worker epoch.

## Verification

- JVM coverage SHALL exercise the audited bright frost stripe, a one-pixel
  feature at a text grid boundary, both Edit Favorites colours for a white
  surface, focused control colours for a black accent, live preset save
  and reload parity, the sampled raster for a 3808×2142 legacy wallpaper,
  and worker cancellation and recovery after a trim.
- Device verification SHALL inspect rendered contrast while settled and
  scrolling, native allocations during legacy wallpaper decode, and glass
  worker output across a foreground trim and stop/resume.
