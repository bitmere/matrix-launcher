# Home glass blockers

## Requirements

### Blocker 1 — text contrast on supported wallpapers

- The wallpaper map SHALL retain, per grid cell, the darkest and
  brightest per-channel values of every source texel that can contribute
  to the filtered cell, so a narrow bright stripe or dark gap between
  sample centres is not missed.
- Text solving SHALL check the full luminance interval (darkest and
  brightest extremes) on the same side of the foreground, using the
  weakest dim across the crop and the minimum feather weight across the
  crop, minus a quantization guard.
- A text section SHALL keep one stable foreground, chosen once against
  an unknown black-to-white backdrop; only the backing opacity and
  feather may change as the layout settles.
- While scrolling, before layout, for an unsampled or out-of-bounds crop,
  and when a solved treatment no longer matches the current layout, the
  section SHALL draw the known-passing fallback treatment, never the
  stale solution and never an unvalidated colour.
- An empty sample list SHALL NOT certify any treatment.
- The empty status row SHALL use the same text policy as every other
  Home section. Toolbar chrome SHALL fall back to a contrasting solid
  fill while scrolling or while its solved tone does not match the
  current crop, map, or size.

### Blocker 2 — imported themes cannot make text invisible

- Theme parsing SHALL resolve every colour role against the actual
  opaque Home base: background over the default background, panel and
  surface over the resolved background, text and secondary over the
  resolved background, accent over the resolved background.
- A translucent role SHALL be composited onto its base; a fully
  transparent foreground that composites to the base SHALL be replaced
  by a contrasting colour; any role that still cannot meet its contrast
  target SHALL be replaced by a visible contrasting fallback, except an
  explicitly imported opaque colour on an unchanged background, which
  SHALL still reject the file.
- The resolved (opaque) values SHALL be the single source for both
  solving and drawing: the colour scheme, the badge helper, the chrome
  solver, and the text fallback all read the same resolved roles.
- Badge foreground and fill SHALL both be opaque, and the foreground
  SHALL meet the text target against the fill.

### Blocker 3 — foreground memory trim

- Wallpaper work SHALL be gated by an explicit state machine with
  READY, PRESSURE, STOPPED, and FAILED states. Only READY permits new
  work, and only the exact epoch that started work may publish its
  result.
- A foreground trim SHALL move work to PRESSURE, cancel the in-flight
  job, drop decoded/blurred/map references, and demote the material to
  CHEAP. A repeated trim SHALL NOT restart work or churn the epoch.
- Recovery SHALL happen at the stop/resume cycle: STOPPED resumes to
  READY; PRESSURE does not resume directly.
- An out-of-memory failure SHALL move work to FAILED, which is sticky
  across trim, stop, and resume.
- The decode request SHALL be sized to the decoded-bytes budget for the
  source depth before Coil allocates; a decoded bitmap over budget
  SHALL still fail the work.
- Previous frost SHALL be retained only while a visible consumer fades
  it; when no fade is active the previous frame SHALL be dropped.

## Verification

- JVM tests SHALL cover: a narrow bright stripe and dark gap surviving
  the wallpaper grid; weakest dim and feather weight across a crop;
  first-frame and scrolling fallback behaviour; transparent white,
  light background with dark text, intermediate greys, translucent
  panel/background/accent theme imports; badge and chrome alpha cases;
  repeated trim, trim during decode, stop/resume, OOM stickiness, and
  work-epoch acceptance.
- On-device verification (TV, not covered by JVM tests): text contrast
  over a striped wallpaper, a transparent-white theme import, and
  repeated memory trims without wallpaper churn or leak.
