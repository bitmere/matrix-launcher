# Glass, motion, and reliability fixes for 3.2.5

## Why

Matrix Launcher 3.2.4 is the latest published release (`versionCode` 215). A source audit of that tree found glass sampling, focus motion, and engine bugs that 3.2.4 did not cover:

- Favorites dock glass can keep a pre-scroll wallpaper crop after the Home list settles.
- A busy AGSL warp slot drops the toolbar or dock lens until the request identity changes.
- Conditional Compose `remember` / animation slots can crash when frost, dialogs, or reduced motion change.
- Quick Action lens travel, FocusLight, and card focus scale still settle on different springs.
- AI poster matching can attach a sequel to the parent film, drop a valid IMDb id after a transient metadata miss, and leave unresolved cards without the Metahub fallback.
- SSE tool-call names can be concatenated, Gemini thought-only streams can return empty, update checks can write state after dispose, Home control can crash on a denied start, and AOT `goAsync()` can outlive the broadcast timeout.

## What changes

- Settle dock glass crops after scroll, retry transient warp misses, keep Compose slots stable, and drive lens/light motion from the shared focus spring.
- Keep Home row animation responsive to a fresh D-pad press, restore Inputs focus after the async load, and align remaining Search/Now Playing/orb motion with reduced-motion policy.
- Tighten AI title matching, keep verified IMDb ids across metadata misses, apply Metahub fallbacks, and harden SSE, update-check, Home-key, and AOT paths.
- Keep the last decoded wallpaper across Home stop/resume, and restore a saved hold frame on cold start, so Home does not flash black while the wallpaper reloads.
- Bump release metadata to `3.2.5` (`versionCode` 216).

## Non-goals

- Do not recycle published wallpaper or warp bitmaps in this change; painters can still hold those rasters.
- Do not change Liquid Glass optical tokens, package identity, or preference keys.
- Do not publish a signed release from this branch.
