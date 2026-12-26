# TV dump fixes, seamless pages, Cinemeta backdrops, and STATIC GPU smoothing

## Why

Live inspection of `v3.2.10` (`versionCode 221`) on a TCL Smart TV Pro (Android 14 / MT5896 / Mali-G52, 60 Hz) identified:
1. A black opaque bottom gradient bar on scrolling pages (`All apps`, `Home settings`, `App channels on Home`) caused by v3.2.10's `matrixScrollEdges` overlay replacing `DST_IN` + `backdrop.draw()`.
2. Full-screen `wide` pages (`All apps`, `App channels on Home`, `Search`, etc.) still drawing an outer `MatrixGlass` rectangular border line around all 4 screen edges.
3. Hard-clipped horizontal edges on Search's `Recent searches` and `Suggested for AI Discovery` chip rows.
4. Cinema hero title/logo jumping ahead of a stale backdrop (`Code 3` over `Beast Games`), `WallpaperTiming.lastDecodeEndMs` stuck at `-1` for Cinema frames, and `CPU_WARP ↔ FROST/SOLID` flicker (`materialChanges=30`) during Cinema switches.
5. No widescreen hero backdrop fallback when SIMKL, TMDB, Stremio, or catalog cards lack a wide artwork URL.
6. Shared mutable `RuntimeShader` uniform race in `MatrixGlassBorder` during concurrent focus crossfades, plus `23 ms` GPU p50 (`194/524` frames ≥ 25 ms) from per-pixel AGSL glow and `Modifier.dropShadow` blur render targets running on unqualified `STATIC` Mali-G52 TVs.
7. Repeated Android 14 `WindowOnBackDispatcher` warnings because `android:enableOnBackInvokedCallback="true"` was missing from `AndroidManifest.xml`.

## What changes

- Restore clipped-strip `DST_IN` + `backdrop.draw()` fading in `matrixScrollEdges` and add `matrixHorizontalScrollEdges` for Search's `Recent searches` and `Suggested for AI Discovery` `LazyRow`s.
- Omit the outer `MatrixGlass` border on full-screen `wide` panels in `MatrixPanel` while keeping the rounded edge rim on floating side-drawer panels, and refine `MatrixPanel` transition easing (`tween(260, FastOutSlowInEasing)`).
- Keep `HomeHeader`'s Cinema title/logo paired with `glassSource.key?.identity`, record `wallpaperTiming.decodeFinished()` for Cinema frames, and retain the previous `cinema:` `ToolbarWarpFrame` while its replacement renders for the same crop/backend/corner/quickActions.
- Add Cinemeta/Metahub widescreen hero backdrop fallback in `CinematicHome.kt` (direct IMDb IDs via `MediaLinks.parseTitle` or exact title+year catalog lookup) with a bounded 96-entry LRU cache including negative hits, plus unit tests in `CinematicHomeTest`.
- Replace `sharedGlowShader` in `MatrixGlassBorder` with a lazy per-border `RuntimeShader` and gate AGSL `drawGlow` and `Modifier.dropShadow` to `MatrixMaterialQuality.FULL`.
- Set `android:enableOnBackInvokedCallback="true"` on `<application>` in `AndroidManifest.xml`.
- Bump version to `3.2.11` (`versionCode 222`).
