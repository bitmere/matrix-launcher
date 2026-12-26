# Search/AI summary glass polish, card polish, and single-pass wallpaper dim (3.2.12)

## Why

Deep live testing of `v3.2.11` on a TCL Smart TV Pro (Android 14 / MT5896 / Mali-G52, 60 Hz) confirmed:
1. `MatrixAiResultSummary` and `SearchProgressGlass` stacked `MatrixGlass.panelMaterial.fillStops` a second time on top of `MatrixPanel`'s own panel scrim, producing dark muddy boxes with tight vertical padding and no visible expand cue.
2. Focusing a `See all` card on Home displayed `"See all"` in the giant hero heading.
3. Media cards missing a poster URL (e.g. *Kuttakkaar* in AI Discovery results) rendered the 3×3 `ic_apps` icon instead of the media poster placeholder.
4. The sliding left focus rail in `MatrixMenu` nearly touched the rounded edge of scaled focused settings pills.
5. `MatrixBackdropState.drawWallpaper` ran a full-screen 1080p wallpaper pass plus a second full-screen alpha-blended `LinearGradient` dim pass on every frame even when settled.

## What changes

- Style `MatrixAiResultSummary` and `SearchProgressGlass` with a soft single-layer translucent `onSurface` tint (`8%`, `14%` focused), `12 dp` corner radius, balanced padding, smooth `animateContentSize()`, explicit `More` / `Less` expand cue, and `.matrixScrollEdges` only when expanded.
- Skip `movieFocus(card)` for `isSeeAllCard()` tiles in `MatrixHomeSurface`.
- Render `PosterStateMark(PosterState.Error)` instead of `ic_apps` for missing-poster media cards in `MatrixCards`.
- Add `4 dp` start content padding to `MatrixMenu` for clean spacing beside the sliding focus rail.
- Pre-composite the `GlassDim` gradient once per settled bitmap in `MatrixBackdropState` (falling back to live dual-pass only during active `outgoing` crossfades).
- Bump version to `3.2.12` (`versionCode 223`).
