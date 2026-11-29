# Matrix Home glass blockers

## Why

The glass audit of the `matrix-home-glass-scrims` branch found three
blockers that stop the branch being PR-ready:

1. Home text can fail contrast on a supported wallpaper. The contrast map
   holds one filtered RGB value per grid cell, so a narrow bright stripe
   behind a glyph can fall between samples (worst case ~1.69:1 against
   white text before the glyph shadow). Scrolling keeps the previous
   treatment, newly composed rows start unvalidated, and an empty sample
   used to pass automatically.
2. An accepted imported theme can make Home text invisible.
   `{"text":"#00FFFFFF"}` passes validation at 21:1 because contrast
   ignores alpha; the solvers could then accept the transparent colour and
   pass it to labels, and the badge helper could return a transparent
   foreground over a translucent panel.
3. A foreground memory trim restarts the expensive wallpaper work. Every
   trim cleared the owner and bumped a worker key while RESUMED, so Home
   scheduled another decode, blur, and map build; repeated trims churn
   allocations on the TCL before an OOM forces the sticky fallback.

## Change

- Preserve per-cell light/dark extrema when building the wallpaper map and
  solve text against the luminance interval, accounting conservatively for
  dim and feather variation. Text keeps one stable foreground per section,
  chosen against an unknown backdrop; only the backing changes as the
  layout settles. A stale or missing solution falls back to that
  known-passing treatment, including the empty status row and the toolbar
  chrome.
- Resolve every imported theme role against the actual opaque Home base
  and use the same resolved values for solving and drawing. Alpha-bearing
  values are composited onto their base, recovered to opaque where they
  still read, or migrated to a visible fallback; an explicitly imported
  opaque colour that cannot read still rejects the file.
- Gate wallpaper work behind an explicit state machine
  (READY / PRESSURE / STOPPED / FAILED). A foreground trim parks work and
  demotes the material to CHEAP, cancels the in-flight job, and drops its
  references; the defined recovery point is the stop/resume cycle. An OOM
  is sticky. The decode request is bounded before Coil allocates, so the
  size check no longer happens only after the decoded result returns.
  Previous frost is retained only while a visible consumer fades it.

## Out of scope

The audit's six SHOULD-FIX items and the one NIT are not part of this
change. Frame times, actual GPU memory, on-device leaks, and rendered
quality still need a TV and are not verified by this branch.
